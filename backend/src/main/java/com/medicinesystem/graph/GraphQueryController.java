package com.medicinesystem.graph;

import com.medicinesystem.common.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/graph")
public class GraphQueryController {

    private final GraphQueryRepository graphQueryRepository;

    public GraphQueryController(GraphQueryRepository graphQueryRepository) {
        this.graphQueryRepository = graphQueryRepository;
    }

    @GetMapping("/syndrome-scores")
    public ApiResponse<List<GraphQueryRepository.SyndromeScore>> syndromeScores(@RequestParam("symptom") String symptom) {
        return ApiResponse.ok(graphQueryRepository.syndromeScoresForSymptom(symptom));
    }

    @GetMapping("/prescriptions")
    public ApiResponse<List<String>> prescriptions(@RequestParam("syndrome") String syndrome) {
        return ApiResponse.ok(graphQueryRepository.prescriptionsForSyndrome(syndrome));
    }

    @GetMapping("/herbs")
    public ApiResponse<List<String>> herbs(@RequestParam("prescription") String prescription) {
        return ApiResponse.ok(graphQueryRepository.herbsForPrescription(prescription));
    }

    @GetMapping("/symptoms")
    public ApiResponse<List<String>> symptoms(@RequestParam(value = "limit", required = false, defaultValue = "5000") int limit) {
        return ApiResponse.ok(graphQueryRepository.listSymptoms(limit));
    }
}
