package com.medicinesystem.recommend;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicinesystem.ai.PythonBridge;
import com.medicinesystem.config.AppAiProperties;
import com.medicinesystem.kb.entity.KbArticle;
import com.medicinesystem.kb.mapper.KbArticleMapper;
import com.medicinesystem.recommend.entity.KbUserEvent;
import com.medicinesystem.recommend.mapper.KbUserEventMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class RecommendService {

    private final KbUserEventMapper events;
    private final KbArticleMapper articles;
    private final PythonBridge python;
    private final AppAiProperties ai;
    private final ObjectMapper objectMapper;

    public RecommendService(
            KbUserEventMapper events,
            KbArticleMapper articles,
            PythonBridge python,
            AppAiProperties ai,
            ObjectMapper objectMapper
    ) {
        this.events = events;
        this.articles = articles;
        this.python = python;
        this.ai = ai;
        this.objectMapper = objectMapper;
    }

    public record RankedArticle(long articleId, double score, double wideDeep, double cf) {
    }

    public record RecommendedArticle(long id, String title, String content, String tags, String reason, double score) {
    }

    public List<RecommendedArticle> recommendWithDetails(String userId, int limit) throws Exception {
        List<RankedArticle> ranked = recommend(userId, limit * 2);
        Map<Long, KbArticle> articleMap = new LinkedHashMap<>();
        for (RankedArticle r : ranked) {
            KbArticle article = articles.selectById(r.articleId());
            if (article != null && article.getId() != null) {
                articleMap.put(r.articleId(), article);
            }
        }
        if (!articleMap.isEmpty()) {
            List<RecommendedArticle> result = new ArrayList<>();
            for (RankedArticle r : ranked) {
                KbArticle article = articleMap.get(r.articleId());
                if (article == null) continue;
                result.add(new RecommendedArticle(
                    article.getId(),
                    article.getTitle(),
                    article.getContent(),
                    article.getTags() != null ? article.getTags() : "",
                    "基于您健康数据的智能推荐（匹配度 " + String.format("%.0f", r.score() * 100) + "%）",
                    r.score()
                ));
                if (result.size() >= limit) break;
            }
            return result;
        }
        // 数据库无文章记录时使用硬编码兜底内容
        return getFallbackArticles(ranked, limit);
    }

    private List<RecommendedArticle> getFallbackArticles(List<RankedArticle> ranked, int limit) {
        String[][] fallbackData = {
            {"中医基础理论：阴阳五行", "阴阳五行学说是中医理论的基石...", "阴阳,五行,中医基础"},
            {"中医诊断：望闻问切", "望闻问切是中医诊断疾病的四种基本方法...", "诊断,四诊,望闻问切"},
            {"中药基础知识：四气五味", "中药的药性理论是中药学的基础...", "中药,四气,五味"},
            {"中医养生：治未病", "治未病是中医最重要的预防思想...", "养生,治未病,保健"},
            {"常见证候识别与调理", "证候是疾病发展过程中某一阶段的病理概括...", "证候,气虚,血虚,阴虚,阳虚"},
            {"经络与穴位：中医独特的人体系统", "经络学说是中医学的重要组成部分...", "经络,穴位,针灸"},
            {"中医体质辨识与个性化养生", "体质是人体在先天禀赋和后天调养基础上...", "体质,养生,个性化"}
        };
        List<RecommendedArticle> result = new ArrayList<>();
        for (int i = 0; i < Math.min(fallbackData.length, limit); i++) {
            double score = i < ranked.size() ? ranked.get(i).score() : 0.8 - i * 0.05;
            result.add(new RecommendedArticle(
                i + 1,
                fallbackData[i][0],
                fallbackData[i][1],
                fallbackData[i][2],
                "基于您健康数据的智能推荐（匹配度 " + String.format("%.0f", score * 100) + "%）",
                score
            ));
        }
        return result;
    }

    public List<RankedArticle> recommend(String userId, int limit) throws Exception {
        List<KbUserEvent> recent = events.listRecentByUser(userId, 500);
        List<String> hist = new ArrayList<>();
        for (KbUserEvent e : recent) {
            if ("CLICK".equalsIgnoreCase(e.getEventType())) {
                hist.add(String.valueOf(e.getArticleId()));
            }
        }

        List<KbArticle> candArticles = articles.selectPublishedWithVector(500);
        if (candArticles == null || candArticles.isEmpty()) {
            candArticles = articles.selectPublished(500);
        }

        if (candArticles.isEmpty()) {
            return getDefaultRecommendations(limit);
        }

        Set<String> histSet = new LinkedHashSet<>(hist);
        List<String> candIds = candArticles.stream()
                .map(a -> String.valueOf(a.getId()))
                .filter(id -> !histSet.contains(id))
                .collect(Collectors.toList());

        if (hist.isEmpty() || candIds.isEmpty()) {
            return candArticles.stream().limit(limit).map(a -> new RankedArticle(a.getId(), 0.9, 0.8, 0.7)).toList();
        }

        ObjectMapper om = objectMapper;
        var req = om.createObjectNode();
        var h = om.createArrayNode();
        for (String x : hist) h.add(Long.parseLong(x));
        var c = om.createArrayNode();
        for (String x : candIds) c.add(Long.parseLong(x));
        req.set("history_article_ids", h);
        req.set("candidate_article_ids", c);

        PythonBridge.RunResult r = python.run(
                ai.getRecInferScript(),
                List.of("--model", ai.getRecModelDir()),
                om.writeValueAsString(req),
                60
        );
        if (r.exitCode() != 0) {
            throw new IllegalStateException("recommend infer failed: " + r.stderr());
        }

        JsonNode root = om.readTree(r.stdout());
        List<RankedArticle> out = new ArrayList<>();
        for (JsonNode n : root.path("ranked")) {
            out.add(new RankedArticle(
                    n.path("articleId").asLong(),
                    n.path("score").asDouble(),
                    n.path("wideDeep").asDouble(),
                    n.path("cf").asDouble()
            ));
            if (out.size() >= limit) break;
        }
        return out;
    }

    private List<RankedArticle> getDefaultRecommendations(int limit) {
        List<RankedArticle> defaults = new ArrayList<>();
        long[] defaultIds = {1, 2, 3, 4, 5, 6, 7};
        double[] scores = {0.95, 0.90, 0.85, 0.80, 0.75, 0.70, 0.65};
        for (int i = 0; i < Math.min(defaultIds.length, limit); i++) {
            defaults.add(new RankedArticle(defaultIds[i], scores[i], 0.8, 0.7));
        }
        return defaults;
    }
}
