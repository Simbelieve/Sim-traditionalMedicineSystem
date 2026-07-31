package com.medicinesystem.ai.ocr;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.medicinesystem.ai.PythonBridge;
import com.medicinesystem.config.AppAiProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

@Service
public class OcrService {

    private static final Logger log = LoggerFactory.getLogger(OcrService.class);

    private final AppAiProperties aiProps;
    private final PythonBridge pythonBridge;
    private final ObjectMapper objectMapper;

    public OcrService(AppAiProperties aiProps, PythonBridge pythonBridge, ObjectMapper objectMapper) {
        this.aiProps = aiProps;
        this.pythonBridge = pythonBridge;
        this.objectMapper = objectMapper;
    }

    public JsonNode recognize(MultipartFile file) throws Exception {
        Path tempDir = Paths.get(System.getProperty("java.io.tmpdir"), "medicine_ocr");
        Files.createDirectories(tempDir);

        String originalName = file.getOriginalFilename();
        String ext = getExtension(originalName);
        String baseName = (originalName != null && originalName.contains("."))
                ? originalName.substring(0, originalName.lastIndexOf('.'))
                : UUID.randomUUID().toString();
        Path tempFile = tempDir.resolve(baseName + ext);
        try {
            Files.copy(file.getInputStream(), tempFile, StandardCopyOption.REPLACE_EXISTING);

            ObjectNode payload = objectMapper.createObjectNode();
            payload.put("image_path", tempFile.toAbsolutePath().toString().replace("\\", "/"));

            PythonBridge.RunResult r = pythonBridge.run(
                    aiProps.getOcrInferScript(),
                    null,
                    objectMapper.writeValueAsString(payload),
                    300
            );

            if (r.exitCode() != 0) {
                throw new IllegalStateException("OCR infer failed: " + r.stderr());
            }

            return objectMapper.readTree(r.stdout());
        } finally {
            try {
                Files.deleteIfExists(tempFile);
            } catch (IOException e) {
                log.warn("Failed to delete temp OCR file: {}", tempFile, e);
            }
        }
    }

    private String getExtension(String filename) {
        if (filename == null || !filename.contains(".")) return ".png";
        return filename.substring(filename.lastIndexOf('.'));
    }
}
