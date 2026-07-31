package com.medicinesystem.ai.ner;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicinesystem.ai.PythonBridge;
import com.medicinesystem.config.AppAiProperties;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
public class NerService {

    private final AppAiProperties aiProps;
    private final PythonBridge pythonBridge;
    private final ObjectMapper objectMapper;

    public NerService(AppAiProperties aiProps, PythonBridge pythonBridge, ObjectMapper objectMapper) {
        this.aiProps = aiProps;
        this.pythonBridge = pythonBridge;
        this.objectMapper = objectMapper;
    }

    public record NerEntity(String text, String label, int start, int end) {
    }

    public record NerResponse(List<NerEntity> entities, String rawModelJson) {
    }

    public NerResponse extract(String text) throws Exception {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("text is empty");
        }

        String payload = objectMapper.createObjectNode().put("text", text).toString();
        PythonBridge.RunResult r = pythonBridge.run(
                aiProps.getNerInferScript(),
                List.of("--model", aiProps.getNerModelDir()),
                payload,
                60
        );
        if (r.exitCode() != 0) {
            throw new IllegalStateException("NER infer failed: " + r.stderr());
        }

        JsonNode root = objectMapper.readTree(r.stdout());
        List<NerEntity> entities = new ArrayList<>();
        if (root.has("entities") && root.get("entities").isArray()) {
            for (JsonNode n : root.get("entities")) {
                entities.add(new NerEntity(
                        n.path("text").asText(""),
                        n.path("label").asText(""),
                        n.path("start").asInt(-1),
                        n.path("end").asInt(-1)
                ));
            }
        }
        return new NerResponse(entities, r.stdout());
    }
}
