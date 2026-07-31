package com.medicinesystem.medical;

import com.medicinesystem.common.ApiResponse;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/medical/followups")
public class FollowupVisitController {

    private final FollowupVisitService followupVisitService;

    public FollowupVisitController(FollowupVisitService followupVisitService) {
        this.followupVisitService = followupVisitService;
    }

    public record FollowupRequest(@NotBlank String userId, long previousDiagnosisId, @NotBlank String sessionId, String notes) {
    }

    @PostMapping
    public ApiResponse<Long> create(@RequestBody FollowupRequest req) {
        return ApiResponse.ok(followupVisitService.create(req.userId(), req.previousDiagnosisId(), req.sessionId(), req.notes()));
    }
}
