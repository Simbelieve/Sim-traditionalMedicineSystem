package com.medicinesystem.ai.classifier;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.medicinesystem.ai.PythonBridge;
import com.medicinesystem.config.AppAiProperties;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
public class SyndromeClassifierService {

    private final AppAiProperties aiProps;
    private final PythonBridge pythonBridge;
    private final ObjectMapper objectMapper;

    public SyndromeClassifierService(AppAiProperties aiProps, PythonBridge pythonBridge, ObjectMapper objectMapper) {
        this.aiProps = aiProps;
        this.pythonBridge = pythonBridge;
        this.objectMapper = objectMapper;
    }

    public record SyndromeResult(String syndrome, double confidence) {}

    public List<SyndromeResult> classify(List<String> symptoms, int topK) throws Exception {
        if (symptoms == null || symptoms.isEmpty()) {
            return List.of();
        }

        ObjectNode payload = objectMapper.createObjectNode();
        ArrayNode symArr = payload.putArray("symptoms");
        for (String s : symptoms) symArr.add(s);
        payload.put("top_k", topK > 0 ? topK : 5);

        PythonBridge.RunResult r = pythonBridge.run(
                aiProps.getSyndromeInferScript(),
                List.of("--model", aiProps.getSyndromeModelDir()),
                objectMapper.writeValueAsString(payload),
                30
        );

        if (r.exitCode() != 0) {
            throw new IllegalStateException("syndrome classifier infer failed: " + r.stderr());
        }

        JsonNode root = objectMapper.readTree(r.stdout());
        List<SyndromeResult> results = new ArrayList<>();
        if (root.has("syndromes") && root.get("syndromes").isArray()) {
            for (JsonNode n : root.get("syndromes")) {
                results.add(new SyndromeResult(
                        n.path("syndrome").asText(""),
                        n.path("confidence").asDouble(0.0)
                ));
            }
        }
        return results;
    }
}
