package com.medicinesystem.ai.ner;

import com.medicinesystem.common.ApiResponse;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/ai/ner")
public class NerController {

    private final NerService nerService;

    public NerController(NerService nerService) {
        this.nerService = nerService;
    }

    public record NerRequest(String text) {
    }

    @PostMapping("/extract")
    public ApiResponse<NerService.NerResponse> extract(@RequestBody NerRequest req) throws Exception {
        return ApiResponse.ok(nerService.extract(req.text()));
    }
}
