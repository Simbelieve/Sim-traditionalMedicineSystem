package com.medicinesystem.ai.ocr;

import com.fasterxml.jackson.databind.JsonNode;
import com.medicinesystem.common.ApiResponse;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/prescriptions/ocr")
public class OcrController {

    private final OcrService ocrService;

    public OcrController(OcrService ocrService) {
        this.ocrService = ocrService;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<JsonNode> recognize(@RequestParam("file") MultipartFile file) {
        if (file.isEmpty()) {
            return ApiResponse.error("400", "请选择要识别的处方图片");
        }
        try {
            JsonNode result = ocrService.recognize(file);
            return ApiResponse.ok(result);
        } catch (Exception e) {
            return ApiResponse.error("OCR_ERROR", "处方识别失败: " + e.getMessage());
        }
    }
}
