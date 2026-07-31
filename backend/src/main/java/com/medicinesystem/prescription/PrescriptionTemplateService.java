package com.medicinesystem.prescription;

import com.medicinesystem.prescription.entity.PrescriptionTemplate;
import com.medicinesystem.prescription.mapper.PrescriptionTemplateMapper;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.*;

@Service
public class PrescriptionTemplateService {

    private final PrescriptionTemplateMapper mapper;

    public PrescriptionTemplateService(PrescriptionTemplateMapper mapper) {
        this.mapper = mapper;
    }

    public long create(PrescriptionTemplate t) {
        mapper.insert(t);
        return t.getId();
    }

    public void update(PrescriptionTemplate t) {
        mapper.update(t);
    }

    public void delete(long id) {
        mapper.deleteById(id);
    }

    public PrescriptionTemplate get(long id) {
        return mapper.selectById(id);
    }

    public List<PrescriptionTemplate> listPublished(int limit) {
        return mapper.selectPublished(limit);
    }

    public List<PrescriptionTemplate> listAll(int limit) {
        return mapper.selectAll(limit);
    }

    public List<Map<String, Object>> recommendForPatient(List<String> symptoms, List<String> syndromes) {
        List<PrescriptionTemplate> all = mapper.selectPublished(200);
        if (all.isEmpty()) return List.of();

        Set<String> keywords = new HashSet<>();
        if (symptoms != null) keywords.addAll(symptoms.stream().map(String::toLowerCase).collect(Collectors.toSet()));
        if (syndromes != null) keywords.addAll(syndromes.stream().map(String::toLowerCase).collect(Collectors.toSet()));

        List<Map<String, Object>> scored = new ArrayList<>();
        for (PrescriptionTemplate t : all) {
            String indications = (t.getIndications() == null ? "" : t.getIndications().toLowerCase());
            String desc = (t.getDescription() == null ? "" : t.getDescription().toLowerCase());
            String combined = indications + "，" + desc;

            int matchCount = 0;
            for (String kw : keywords) {
                if (kw.length() >= 2 && combined.contains(kw)) {
                    matchCount++;
                }
            }
            if (matchCount > 0) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", t.getId());
                item.put("name", t.getName());
                item.put("description", t.getDescription());
                item.put("indications", t.getIndications());
                item.put("herbs", t.getHerbs());
                item.put("usageGuide", t.getUsageGuide());
                item.put("contraindications", t.getContraindications());
                item.put("matchScore", matchCount);
                scored.add(item);
            }
        }

        scored.sort((a, b) -> Integer.compare((int) b.get("matchScore"), (int) a.get("matchScore")));
        return scored.stream().limit(10).collect(Collectors.toList());
    }
}
