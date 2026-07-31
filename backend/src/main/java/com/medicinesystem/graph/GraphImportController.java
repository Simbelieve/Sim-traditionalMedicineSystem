package com.medicinesystem.graph;

import com.medicinesystem.common.ApiResponse;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/graph/import")
public class GraphImportController {

    private final GraphImportService graphImportService;

    public GraphImportController(GraphImportService graphImportService) {
        this.graphImportService = graphImportService;
    }

    @PostMapping("/quadruples")
    public ApiResponse<GraphImportService.ImportStats> importQuadruples() {
        return ApiResponse.ok(graphImportService.importConfiguredQuadruplesFile());
    }
}
