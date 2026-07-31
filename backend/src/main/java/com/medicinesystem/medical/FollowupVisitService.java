package com.medicinesystem.medical;

import com.medicinesystem.medical.entity.FollowupVisit;
import com.medicinesystem.medical.mapper.FollowupVisitMapper;
import org.springframework.stereotype.Service;

@Service
public class FollowupVisitService {

    private final FollowupVisitMapper mapper;

    public FollowupVisitService(FollowupVisitMapper mapper) {
        this.mapper = mapper;
    }

    public long create(String userId, long previousDiagnosisId, String sessionId, String notes) {
        FollowupVisit v = new FollowupVisit();
        v.setUserId(userId);
        v.setPreviousDiagnosisId(previousDiagnosisId);
        v.setSessionId(sessionId);
        v.setNotes(notes);
        mapper.insert(v);
        return v.getId();
    }
}
