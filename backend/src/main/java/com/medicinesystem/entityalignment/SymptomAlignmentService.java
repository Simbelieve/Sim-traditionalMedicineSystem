package com.medicinesystem.entityalignment;

import com.medicinesystem.graph.GraphQueryRepository;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
public class SymptomAlignmentService {

    private final GraphQueryRepository graphQueryRepository;

    public SymptomAlignmentService(GraphQueryRepository graphQueryRepository) {
        this.graphQueryRepository = graphQueryRepository;
    }

    /**
     * 将口语 mention 对齐到图谱中的标准症状实体名（仅能匹配图谱中存在的字符串；不做主观同义词编造）。
     */
    public List<String> alignMentions(List<String> mentions, int symptomDictLimit) {
        if (mentions == null || mentions.isEmpty()) {
            return List.of();
        }
        List<String> dict = graphQueryRepository.listSymptoms(symptomDictLimit);
        Set<String> dictSet = new LinkedHashSet<>(dict);

        List<String> out = new ArrayList<>();
        for (String m : mentions) {
            if (m == null) {
                continue;
            }
            String mm = m.trim();
            if (mm.isEmpty()) {
                continue;
            }
            if (dictSet.contains(mm)) {
                out.add(mm);
                continue;
            }
            // 轻量包含匹配：仅当 mention 被某个症状名包含，或症状名被 mention 包含
            String hit = null;
            for (String s : dict) {
                if (s == null) continue;
                if (s.contains(mm) || mm.contains(s)) {
                    hit = s;
                    break;
                }
            }
            if (hit != null) {
                out.add(hit);
            }
        }
        return out.stream().distinct().toList();
    }

    public String normalizeText(String text) {
        if (text == null) return "";
        return text.trim().toLowerCase(Locale.ROOT);
    }
}
