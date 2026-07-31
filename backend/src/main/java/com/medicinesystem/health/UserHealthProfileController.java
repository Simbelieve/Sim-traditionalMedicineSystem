package com.medicinesystem.health;

import com.medicinesystem.common.ApiResponse;
import com.medicinesystem.medical.DiagnosisRequestService;
import com.medicinesystem.medical.entity.DiagnosisRequest;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/health-profile")
public class UserHealthProfileController {

    private final UserHealthProfileService profileService;
    private final DiagnosisRequestService diagnosisRequestService;

    public UserHealthProfileController(UserHealthProfileService profileService, DiagnosisRequestService diagnosisRequestService) {
        this.profileService = profileService;
        this.diagnosisRequestService = diagnosisRequestService;
    }

    @GetMapping("/{userId}")
    public ApiResponse<UserHealthProfile> getProfile(@PathVariable String userId) {
        UserHealthProfile profile = profileService.getProfile(userId);
        if (profile == null) {
            profile = profileService.getOrCreateProfile(userId, "用户" + userId, "PATIENT");
        }
        return ApiResponse.ok(profile);
    }

    @PostMapping("/create")
    public ApiResponse<UserHealthProfile> createProfile(
            @RequestParam String userId,
            @RequestParam String userName,
            @RequestParam(defaultValue = "PATIENT") String role) {
        UserHealthProfile profile = profileService.getOrCreateProfile(userId, userName, role);
        return ApiResponse.ok(profile);
    }

    @PostMapping("/{userId}/symptom")
    public ApiResponse<Object> addSymptom(@PathVariable String userId, @RequestBody SymptomRequest req) {
        profileService.getOrCreateProfile(userId, "用户" + userId, "PATIENT");
        profileService.addSymptom(userId, req.symptom());
        return ApiResponse.ok(null);
    }

    @PostMapping("/{userId}/syndrome")
    public ApiResponse<Object> addSyndrome(@PathVariable String userId, @RequestBody SyndromeRequest req) {
        profileService.addSyndrome(userId, req.syndrome());
        return ApiResponse.ok(null);
    }

    @GetMapping("/patients")
    public ApiResponse<List<UserHealthProfile>> getPatients(
            @RequestParam(defaultValue = "100") int limit) {
        return ApiResponse.ok(profileService.getPatients(limit));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Object> deleteProfile(@PathVariable Long id) {
        profileService.deleteProfile(id);
        return ApiResponse.ok(null);
    }

    @GetMapping("/{userId}/diagnoses")
    public ApiResponse<List<DiagnosisRequest>> getUserDiagnoses(
            @PathVariable String userId,
            @RequestParam(defaultValue = "50") int limit) {
        return ApiResponse.ok(diagnosisRequestService.listByUserId(userId, limit));
    }

    @GetMapping("/diagnoses/all")
    public ApiResponse<List<DiagnosisRequest>> getAllDiagnoses(
            @RequestParam(defaultValue = "100") int limit) {
        return ApiResponse.ok(diagnosisRequestService.listAll(limit));
    }

    @PostMapping("/{userId}/username")
    public ApiResponse<Object> updateUserName(@PathVariable String userId, @RequestBody UserNameRequest req) {
        profileService.updateUserName(userId, req.userName());
        return ApiResponse.ok(null);
    }

    public record SymptomRequest(String symptom) {}
    public record SyndromeRequest(String syndrome) {}
    public record UserNameRequest(String userName) {}
}