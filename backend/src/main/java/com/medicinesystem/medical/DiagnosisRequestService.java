package com.medicinesystem.medical;

import com.medicinesystem.medical.entity.DiagnosisRequest;
import com.medicinesystem.medical.mapper.DiagnosisRequestMapper;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class DiagnosisRequestService {

    private final DiagnosisRequestMapper mapper;

    public DiagnosisRequestService(DiagnosisRequestMapper mapper) {
        this.mapper = mapper;
    }

    public long createDraftAi(String userId, String sessionId, String aiPayloadJson) {
        DiagnosisRequest r = new DiagnosisRequest();
        r.setUserId(userId);
        r.setSessionId(sessionId);
        r.setAiPayloadJson(aiPayloadJson);
        r.setStatus("DRAFT_AI");
        mapper.insert(r);
        return r.getId();
    }

    public List<DiagnosisRequest> listDrafts(int limit) {
        return mapper.listByStatus("DRAFT_AI", limit);
    }

    public DiagnosisRequest get(long id) {
        return mapper.selectById(id);
    }

    public List<DiagnosisRequest> listByUserId(String userId, int limit) {
        return mapper.listByUserId(userId, limit);
    }

    public List<DiagnosisRequest> listAll(int limit) {
        return mapper.listAll(limit);
    }
}
