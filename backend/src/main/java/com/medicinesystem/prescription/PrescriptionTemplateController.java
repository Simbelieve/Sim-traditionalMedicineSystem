package com.medicinesystem.prescription;

import com.medicinesystem.common.ApiResponse;
import com.medicinesystem.prescription.entity.PrescriptionTemplate;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/prescriptions/templates")
public class PrescriptionTemplateController {

    private final PrescriptionTemplateService service;

    public PrescriptionTemplateController(PrescriptionTemplateService service) {
        this.service = service;
    }

    public record CreateRequest(
            @NotBlank String name, String description, String indications,
            String herbs, String usageGuide, String contraindications, String status
    ) {}

    @PostMapping
    public ApiResponse<Long> create(@RequestBody CreateRequest req) {
        PrescriptionTemplate t = new PrescriptionTemplate();
        t.setName(req.name());
        t.setDescription(req.description());
        t.setIndications(req.indications());
        t.setHerbs(req.herbs());
        t.setUsageGuide(req.usageGuide());
        t.setContraindications(req.contraindications());
        t.setStatus(req.status() == null || req.status().isBlank() ? "DRAFT" : req.status());
        return ApiResponse.ok(service.create(t));
    }

    @PutMapping("/{id}")
    public ApiResponse<Object> update(@PathVariable long id, @RequestBody CreateRequest req) {
        PrescriptionTemplate t = new PrescriptionTemplate();
        t.setId(id);
        t.setName(req.name());
        t.setDescription(req.description());
        t.setIndications(req.indications());
        t.setHerbs(req.herbs());
        t.setUsageGuide(req.usageGuide());
        t.setContraindications(req.contraindications());
        t.setStatus(req.status() == null || req.status().isBlank() ? "DRAFT" : req.status());
        service.update(t);
        return ApiResponse.ok(null);
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Object> delete(@PathVariable long id) {
        service.delete(id);
        return ApiResponse.ok(null);
    }

    @GetMapping("/{id}")
    public ApiResponse<PrescriptionTemplate> get(@PathVariable long id) {
        return ApiResponse.ok(service.get(id));
    }

    @GetMapping
    public ApiResponse<List<PrescriptionTemplate>> listPublished(@RequestParam(value = "limit", defaultValue = "50") int limit) {
        return ApiResponse.ok(service.listPublished(limit));
    }

    @GetMapping("/all")
    public ApiResponse<List<PrescriptionTemplate>> listAll(@RequestParam(value = "limit", defaultValue = "200") int limit) {
        return ApiResponse.ok(service.listAll(limit));
    }

    @GetMapping("/recommend")
    public ApiResponse<List<Map<String, Object>>> recommend(
            @RequestParam(value = "symptoms", required = false) List<String> symptoms,
            @RequestParam(value = "syndromes", required = false) List<String> syndromes
    ) {
        return ApiResponse.ok(service.recommendForPatient(symptoms, syndromes));
    }
}
