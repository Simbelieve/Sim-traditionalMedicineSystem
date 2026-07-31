package com.medicinesystem.recommend;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicinesystem.health.UserHealthProfile;
import com.medicinesystem.health.UserHealthProfileService;
import jakarta.annotation.PostConstruct;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class SymptomHealthAdviceService {

    public record HealthAdvice(long id, String title, String content, String tags, String reason, double score) {}

    private final UserHealthProfileService profileService;
    private final ObjectMapper objectMapper;

    private List<HealthAdvice> generalAdvice = List.of();
    private Map<String, List<HealthAdvice>> symptomAdviceMap = Map.of();

    public SymptomHealthAdviceService(UserHealthProfileService profileService, ObjectMapper objectMapper) {
        this.profileService = profileService;
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    public void init() {
        try {
            var resource = new ClassPathResource("health-advice.json");
            var root = objectMapper.readTree(resource.getInputStream());

            var ga = new ArrayList<HealthAdvice>();
            for (var node : root.get("generalAdvice")) {
                ga.add(new HealthAdvice(
                    node.get("id").asLong(),
                    node.get("title").asText(),
                    node.get("content").asText(),
                    node.get("tags").asText(),
                    "",
                    node.get("score").asDouble()
                ));
            }
            generalAdvice = List.copyOf(ga);

            var sa = new LinkedHashMap<String, List<HealthAdvice>>();
            var symObj = root.get("symptomAdvice");
            if (symObj != null) symObj.fieldNames().forEachRemaining(sym -> {
                var list = new ArrayList<HealthAdvice>();
                for (var node : symObj.get(sym)) {
                    list.add(new HealthAdvice(
                        node.get("id").asLong(),
                        node.get("title").asText(),
                        node.get("content").asText(),
                        node.get("tags").asText(),
                        "根据您近期有「" + sym + "」症状的记录",
                        node.get("score").asDouble()
                    ));
                }
                sa.put(sym, List.copyOf(list));
            });
            symptomAdviceMap = Map.copyOf(sa);
        } catch (Exception e) {
            throw new RuntimeException("Failed to load health-advice.json", e);
        }
    }

    public List<HealthAdvice> recommend(String userId, int limit) {
        UserHealthProfile profile = profileService.getProfile(userId);
        List<String> userSymptoms = new ArrayList<>();
        if (profile != null && profile.getSymptomsHistory() != null && !profile.getSymptomsHistory().isBlank()) {
            for (String s : profile.getSymptomsHistory().split(",")) {
                s = s.trim().replace("\"", "");
                if (!s.isEmpty()) userSymptoms.add(s);
            }
        }

        if (userSymptoms.isEmpty()) {
            return generalAdvice.subList(0, Math.min(generalAdvice.size(), limit));
        }

        Map<String, HealthAdvice> matched = new LinkedHashMap<>();
        for (String symptom : userSymptoms) {
            List<HealthAdvice> adviceList = symptomAdviceMap.get(symptom);
            if (adviceList != null) {
                for (HealthAdvice a : adviceList) {
                    matched.putIfAbsent(a.title(), a);
                }
            }
        }

        if (matched.size() < limit) {
            for (HealthAdvice a : generalAdvice) {
                matched.putIfAbsent(a.title(), a);
                if (matched.size() >= limit * 2) break;
            }
        }

        List<HealthAdvice> result = new ArrayList<>(matched.values());
        result.sort((a, b) -> Double.compare(b.score(), a.score()));
        return result.subList(0, Math.min(result.size(), limit));
    }
}
