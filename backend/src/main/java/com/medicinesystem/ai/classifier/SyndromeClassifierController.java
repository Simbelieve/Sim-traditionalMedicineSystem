package com.medicinesystem.ai.classifier;

import com.medicinesystem.common.ApiResponse;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/ai/syndrome")
public class SyndromeClassifierController {

    private final SyndromeClassifierService classifierService;

    public SyndromeClassifierController(SyndromeClassifierService classifierService) {
        this.classifierService = classifierService;
    }

    public record ClassifyRequest(List<String> symptoms, int topK) {}

    @PostMapping("/classify")
    public ApiResponse<List<SyndromeClassifierService.SyndromeResult>> classify(@RequestBody ClassifyRequest req) {
        try {
            List<SyndromeClassifierService.SyndromeResult> results = classifierService.classify(req.symptoms(), req.topK());
            return ApiResponse.ok(results);
        } catch (Exception e) {
            return ApiResponse.error("CLASSIFY_ERROR", "证候分类服务暂不可用: " + e.getMessage());
        }
    }
}
