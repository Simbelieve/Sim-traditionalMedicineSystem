package com.medicinesystem.ai.rag;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.medicinesystem.ai.PythonBridge;
import com.medicinesystem.ai.ner.NerService;
import com.medicinesystem.chat.ChatSessionRepository;
import com.medicinesystem.chat.RagSessionState;
import com.medicinesystem.config.AppAiProperties;
import com.medicinesystem.entityalignment.SymptomAlignmentService;
import com.medicinesystem.graph.GraphQueryRepository;
import com.medicinesystem.health.UserHealthProfileService;
import com.medicinesystem.medical.DiagnosisRequestService;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;

@Service
public class RagChatService {

    private static final Logger log = LoggerFactory.getLogger(RagChatService.class);

    private final GraphQueryRepository graph;
    private final ChatSessionRepository sessions;
    private final SymptomAlignmentService aligner;
    private final NerService ner;
    private final PythonBridge python;
    private final AppAiProperties ai;
    private final ObjectMapper objectMapper;
    private final UserHealthProfileService healthProfileService;
    private final DiagnosisRequestService diagnosisRequestService;

    public RagChatService(
            GraphQueryRepository graph,
            ChatSessionRepository sessions,
            SymptomAlignmentService aligner,
            NerService ner,
            PythonBridge python,
            AppAiProperties ai,
            ObjectMapper objectMapper,
            UserHealthProfileService healthProfileService,
            DiagnosisRequestService diagnosisRequestService
    ) {
        this.graph = graph;
        this.sessions = sessions;
        this.aligner = aligner;
        this.ner = ner;
        this.python = python;
        this.ai = ai;
        this.objectMapper = objectMapper;
        this.healthProfileService = healthProfileService;
        this.diagnosisRequestService = diagnosisRequestService;
    }

    public record HeatmapItem(String label, double confidence) {}
    public record PrescriptionInfo(String name, List<String> herbs, String syndrome, double confidence) {}

    public record RagTurnResult(
            String sessionId, String nextQuestion,
            List<HeatmapItem> syndromeHeatmap, List<PrescriptionInfo> prescriptions,
            List<String> removedHallucinations, JsonNode debug
    ) {}

    /**
     * 应用启动时预热 T5 模型（异步，不阻塞启动）。
     * 首次推理需要加载 LoRA 权重（~300MB），预热可减少首请求延迟。
     */
    @PostConstruct
    public void warmupT5() {
        CompletableFuture.runAsync(() -> {
            try {
                log.info("Warming up T5 model...");
                PythonBridge.RunResult r = python.run(
                        ai.getT5InferScript(),
                        List.of("--model", ai.getT5ModelDir(), "--warmup"),
                        "{}",
                        120
                );
                if (r.exitCode() == 0) {
                    log.info("T5 model warmup completed");
                } else {
                    log.warn("T5 model warmup failed (non-fatal): {}", r.stderr());
                }
            } catch (Exception e) {
                log.warn("T5 model warmup error (non-fatal): {}", e.getMessage());
            }
        });
    }

    public RagTurnResult turn(String sessionId, String userId, List<String> selectedSymptoms, String userText,
                               Consumer<String> progress) throws Exception {
        try {
        RagSessionState state;
        String sid = sessionId;
        if (sid == null || sid.isBlank()) {
            state = new RagSessionState();
            state.setUserId(userId);
            sid = sessions.createSession(state);
            log.info("[SESSION] Created new session: {} (no sessionId from client)", sid);
        } else {
            state = sessions.find(sid).orElseGet(RagSessionState::new);
            state.setUserId(userId);
            log.info("[SESSION] Loaded session: {} turn={} askedSymptoms={} confirmedSymptoms={}",
                    sid, state.getTurn(), state.getAskedSymptoms(), state.getConfirmedSymptoms());
        }
        state.setTurn(state.getTurn() + 1);

        // 检测用户是否对上轮追问做出肯定回答
        if (userText != null && !userText.isBlank() && state.getLastQuestion() != null) {
            String lastQ = state.getLastQuestion();
            boolean isPositive = userText.trim().length() <= 10
                && (userText.contains("是") || userText.contains("有") || userText.contains("对") || userText.contains("嗯"))
                && !userText.contains("没有") && !userText.contains("不是")
                && !userText.contains("没");
            
            if (isPositive) {
                // 提取上轮追问中的症状名 «X»
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("「([^」]+)」").matcher(lastQ);
                if (m.find()) {
                    String confirmedSymptom = m.group(1);
                    if (!state.getConfirmedSymptoms().contains(confirmedSymptom)) {
                        state.getConfirmedSymptoms().add(confirmedSymptom);
                        log.info("[SESSION] Auto-confirmed symptom from positive reply: {}", confirmedSymptom);
                    }
                }
            }
        }

        if (progress != null) progress.accept("{\"stage\":\"\\u5904\\u7406\\u60a3\\u8005\\u75c7\\u72b6...\",\"estimated\":20}");

        if (selectedSymptoms != null) {
            for (String s : selectedSymptoms) {
                if (s == null || s.isBlank()) continue;
                if (!state.getConfirmedSymptoms().contains(s)) {
                    state.getConfirmedSymptoms().add(s);
                }
            }
            healthProfileService.getOrCreateProfile(userId, "用户" + userId, "PATIENT");
            for (String s : selectedSymptoms) {
                if (s != null && !s.isBlank()) {
                    healthProfileService.addSymptom(userId, s);
                }
            }
        }

        List<String> removed = new ArrayList<>();
        if (userText != null && !userText.isBlank()) {
            if (progress != null) progress.accept("{\"stage\":\"\\u6b63\\u5728\\u89e3\\u6790\\u60a8\\u7684\\u63cf\\u8ff0...\",\"estimated\":25}");
            try {
                NerService.NerResponse nerResp = ner.extract(userText);
                List<String> mentions = nerResp.entities().stream().map(NerService.NerEntity::text).toList();
                List<String> aligned = aligner.alignMentions(mentions, 5000);
                for (String a : aligned) {
                    if (!state.getConfirmedSymptoms().contains(a)) {
                        state.getConfirmedSymptoms().add(a);
                    }
                }
            } catch (Exception e) {
                log.error("NER extraction failed for userText={}: {}", userText, e.getMessage());
            }
        }

        if (progress != null) progress.accept("{\"stage\":\"\\u6b63\\u5728\\u67e5\\u8be2\\u77e5\\u8bc6\\u56fe\\u8c31...\",\"estimated\":20}");

        // syndrome scoring
        Map<String, Double> merged = new LinkedHashMap<>();
        List<String> confirmed = state.getConfirmedSymptoms();
        if (!confirmed.isEmpty()) {
            for (GraphQueryRepository.SyndromeScore sc : graph.syndromeScoresForSymptoms(confirmed)) {
                merged.merge(sc.label(), sc.confidence(), Math::max);
            }
        }
        state.getSyndromeScores().clear();
        state.getSyndromeScores().putAll(merged);

        List<HeatmapItem> heatmap = merged.entrySet().stream()
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                .limit(10)
                .map(e -> new HeatmapItem(e.getKey(), e.getValue()))
                .toList();

        if (heatmap.isEmpty() && !confirmed.isEmpty()) {
            heatmap = List.of(new HeatmapItem("待诊断（知识图谱无匹配数据）", 0.5));
        }

        List<String> topSyndromes = heatmap.stream().map(HeatmapItem::label).limit(3).toList();

        if (progress != null) progress.accept("{\"stage\":\"\\u6b63\\u5728\\u5206\\u6790\\u8bc1\\u5019\\u5173\\u8054...\",\"estimated\":15}");

        // 并行查询 Neo4j：证候的方剂 + 症状
        ObjectNode ctx = objectMapper.createObjectNode();
        ArrayNode syndArr = ctx.putArray("syndromes");
        Map<String, List<String>> syndPrescriptions = topSyndromes.parallelStream()
            .collect(Collectors.toConcurrentMap(y -> y, y -> graph.prescriptionsForSyndrome(y).stream().limit(10).toList()));
        for (String y : topSyndromes) {
            ObjectNode yn = syndArr.addObject();
            yn.put("name", y);
            yn.put("score", merged.getOrDefault(y, 0.0));
            ArrayNode prefs = yn.putArray("prescriptions");
            for (String p : syndPrescriptions.get(y)) prefs.add(p);
        }

        LinkedHashMap<String, Integer> candSym = new LinkedHashMap<>();
        Map<String, List<String>> syndSymptoms = topSyndromes.parallelStream()
            .collect(Collectors.toConcurrentMap(y -> y, graph::symptomsForSyndrome));
        for (String y : topSyndromes) {
            for (String s : syndSymptoms.get(y)) {
                if (state.getConfirmedSymptoms().contains(s)) continue;
                candSym.merge(s, 1, Integer::sum);
            }
        }
        List<String> rankedSymptoms = candSym.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .map(Map.Entry::getKey)
                .filter(s -> !state.getAskedSymptoms().contains(s))
                .limit(8)
                .collect(Collectors.toList());

        // 轮次过多则终止追问
        if (state.getTurn() >= 4 && rankedSymptoms.isEmpty()) {
            log.info("[SESSION] No more candidate symptoms, turn={} askedSymptoms={}", state.getTurn(), state.getAskedSymptoms());
        }
        log.info("[CANDIDATES] rankedSymptoms after filtering: {} (confirmed={} asked={})",
                rankedSymptoms, state.getConfirmedSymptoms(), state.getAskedSymptoms());

        if (progress != null) progress.accept("{\"stage\":\"\\u6b63\\u5728\\u751f\\u6210\\u8bca\\u65ad\\u5efa\\u8bae...\",\"estimated\":20}");

        // 先执行处方详情查询（同步，不依赖T5）
        List<PrescriptionInfo> prescriptions = new ArrayList<>();
        if (!topSyndromes.isEmpty()) {
            try {
                String mainSyndrome = topSyndromes.get(0);
                // 跳过 "待诊断" 占位证候
                if (mainSyndrome.contains("待诊断") || mainSyndrome.contains("无匹配")) {
                    prescriptions.add(new PrescriptionInfo("建议就医", List.of(), "待诊断", 0.5));
                } else {
                    double syndromeConfidence = heatmap.isEmpty() ? 1.0 : heatmap.get(0).confidence();
                    var details = graph.prescriptionDetailsForSyndrome(mainSyndrome, 5);
                    for (var d : details) {
                        prescriptions.add(new PrescriptionInfo(d.name(), d.herbs(), mainSyndrome, syndromeConfidence));
                    }
                    if (details.isEmpty()) {
                        prescriptions.add(new PrescriptionInfo("建议就医 - 无匹配方剂", List.of(), mainSyndrome, syndromeConfidence));
                    }
                }
            } catch (Exception e) {
                log.warn("Prescription detail query failed for syndrome {}: {}", topSyndromes, e.getMessage());
            }
        }

        // ========== T5 模型追问生成 ==========
        // 策略：异步调用 T5（超时 15s），成功用模型输出，失败降级到规则候选池
        String t5Question = null;
        try {
            // 构建包含 KG 上下文的增强请求
            ObjectNode t5req = objectMapper.createObjectNode();

            ArrayNode symArr = t5req.putArray("symptoms");
            for (String s : confirmed) symArr.add(s);

            ArrayNode syndArrForT5 = t5req.putArray("syndromes");
            for (HeatmapItem h : heatmap) {
                ObjectNode sn = syndArrForT5.addObject();
                sn.put("name", h.label());
                sn.put("score", h.confidence());
            }

            ArrayNode candArr = t5req.putArray("candidate_symptoms");
            for (String s : rankedSymptoms) candArr.add(s);

            ArrayNode histArr = t5req.putArray("dialog_history");
            for (Map<String, String> entry : state.getDialogHistory()) {
                ObjectNode hn = histArr.addObject();
                hn.put("role", entry.getOrDefault("role", "patient"));
                hn.put("content", entry.getOrDefault("content", ""));
            }
            t5req.put("turn", state.getTurn());

            String t5Input = objectMapper.writeValueAsString(t5req);

            // 用 CompletableFuture 包装 Python 调用，实现超时控制
            try {
                String resultJson = CompletableFuture.supplyAsync(() -> {
                    try {
                        PythonBridge.RunResult r = python.run(
                                ai.getT5InferScript(),
                                List.of("--model", ai.getT5ModelDir()),
                                t5Input,
                                15
                        );
                        if (r.exitCode() == 0 && r.stdout() != null && !r.stdout().isBlank()) {
                            return r.stdout().trim();
                        }
                        if (r.exitCode() != 0) {
                            log.warn("T5 infer stderr: {}", r.stderr());
                        }
                        return null;
                    } catch (Exception e) {
                        log.warn("T5 infer exception: {}", e.getMessage());
                        return null;
                    }
                }).get(15, TimeUnit.SECONDS);

                if (resultJson != null) {
                    JsonNode t5Resp = objectMapper.readTree(resultJson);
                    if (t5Resp.has("question")) {
                        t5Question = t5Resp.get("question").asText();
                    }
                }
            } catch (Exception e) {
                log.warn("T5 inference timeout or failure, using rule fallback: {}", e.getMessage());
            }
        } catch (Exception e) {
            log.warn("T5 payload build failed, using rule fallback: {}", e.getMessage());
        }

        // 降级：如果 T5 无有效输出，使用规则问题池
        String q;
        if (t5Question != null && !t5Question.isBlank()) {
            // 验证 T5 返回的症状是否在候选列表中
            String t5Symptom = null;
            java.util.regex.Matcher t5m = java.util.regex.Pattern.compile("「([^」]+)」").matcher(t5Question);
            if (t5m.find()) {
                t5Symptom = t5m.group(1);
            }
            if (t5Symptom != null && !t5Symptom.isBlank() && rankedSymptoms.contains(t5Symptom)) {
                q = t5Question;
            } else {
                log.info("[T5-VALIDATE] T5 returned symptom not in candidates (t5='{}', candidates={}), using fallback", t5Symptom, rankedSymptoms);
                List<String> questionPool = rankedSymptoms.stream().map(s -> "您是否伴有「" + s + "」？").toList();
                q = questionPool.isEmpty() ? "请描述您的症状..." : questionPool.get(0);
            }
        } else {
            List<String> questionPool = rankedSymptoms.stream().map(s -> "您是否伴有「" + s + "」？").toList();
            q = questionPool.isEmpty() ? "请描述您的症状..." : questionPool.get(0);
        }

        if (progress != null) progress.accept("{\"stage\":\"\\u6b63\\u5728\\u6821\\u9a8c\\u7ed3\\u679c...\",\"estimated\":5}");

        // 记录对话历史
        List<Map<String, String>> history = state.getDialogHistory();
        if (!history.isEmpty() && history.get(history.size() - 1).get("role").equals("assistant")) {
            // 上一轮是医生提问，本轮可以记录患者回复（如果有 userText）
            if (userText != null && !userText.isBlank()) {
                Map<String, String> patientEntry = new LinkedHashMap<>();
                patientEntry.put("role", "patient");
                patientEntry.put("content", userText);
                history.add(patientEntry);
            }
        }
        Map<String, String> assistantEntry = new LinkedHashMap<>();
        assistantEntry.put("role", "assistant");
        assistantEntry.put("content", q);
        history.add(assistantEntry);
        // 保留最近 10 轮
        if (history.size() > 10) {
            state.getDialogHistory().clear();
            state.getDialogHistory().addAll(history.subList(history.size() - 10, history.size()));
        }

        state.setLastQuestion(q);
        // 从实际返回的问题中提取症状名并加入 askedSymptoms（而非总是取 rankedSymptoms[0]）
        String askedSymptom = null;
        java.util.regex.Matcher qm = java.util.regex.Pattern.compile("「([^」]+)」").matcher(q);
        if (qm.find()) {
            askedSymptom = qm.group(1);
        } else if (!rankedSymptoms.isEmpty()) {
            askedSymptom = rankedSymptoms.get(0);
        }
        if (askedSymptom != null) {
            state.getAskedSymptoms().add(askedSymptom);
            log.info("[SESSION] Marked as asked: {} (from question: \"{}\")", askedSymptom, q.length() > 50 ? q.substring(0, 50) + "..." : q);
        }
        sessions.save(sid, state);

        ObjectNode debug = objectMapper.createObjectNode();
        debug.set("heatmap", objectMapper.valueToTree(heatmap));
        debug.set("top_syndromes", objectMapper.valueToTree(topSyndromes));
        debug.set("candidate_symptoms", objectMapper.valueToTree(rankedSymptoms));
        debug.put("t5_generated", t5Question != null);

        if (progress != null) progress.accept("{\"stage\":\"\\u5373\\u5c06\\u5b8c\\u6210...\",\"estimated\":3}");

        for (HeatmapItem h : heatmap) {
            healthProfileService.addSyndrome(userId, h.label());
        }

        try {
            diagnosisRequestService.createDraftAi(userId, sid, objectMapper.writeValueAsString(debug));
        } catch (Exception e) {
            log.warn("Failed to save diagnosis request for user {} session {}: {}", userId, sid, e.getMessage());
        }

        return new RagTurnResult(sid, q, heatmap, prescriptions, removed, debug);
        } catch (Exception e) {
            log.error("RAG turn failed: {}", e.getMessage(), e);
            throw e;
        }
    }

    // 向后兼容：支持无 progress 调用的旧版
    public RagTurnResult turn(String sessionId, String userId, List<String> selectedSymptoms, String userText) throws Exception {
        return turn(sessionId, userId, selectedSymptoms, userText, null);
    }
}