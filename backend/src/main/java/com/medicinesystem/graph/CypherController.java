package com.medicinesystem.graph;

import com.medicinesystem.common.ApiResponse;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/graph/cypher")
public class CypherController {

    private final CypherQueryService cypherQueryService;

    public CypherController(CypherQueryService cypherQueryService) {
        this.cypherQueryService = cypherQueryService;
    }

    @PostMapping("/read")
    public ApiResponse<List<Map<String, Object>>> read(@RequestBody CypherQueryService.CypherReadRequest req) {
        return ApiResponse.ok(cypherQueryService.readOnly(req));
    }
}
