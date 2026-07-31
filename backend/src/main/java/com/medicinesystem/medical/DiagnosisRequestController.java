package com.medicinesystem.medical;

import com.medicinesystem.common.ApiResponse;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/medical/diagnosis-requests")
public class DiagnosisRequestController {

    private final DiagnosisRequestService diagnosisRequestService;

    public DiagnosisRequestController(DiagnosisRequestService diagnosisRequestService) {
        this.diagnosisRequestService = diagnosisRequestService;
    }

    public record CreateRequest(@NotBlank String userId, @NotBlank String sessionId, @NotBlank String aiPayloadJson) {
    }

    @PostMapping
    public ApiResponse<Long> create(@RequestBody CreateRequest req) {
        return ApiResponse.ok(diagnosisRequestService.createDraftAi(req.userId(), req.sessionId(), req.aiPayloadJson()));
    }
}
