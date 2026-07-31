package com.medicinesystem.medical.entity;

import java.time.LocalDateTime;

public class FollowupVisit {
    private Long id;
    private String userId;
    private Long previousDiagnosisId;
    private String sessionId;
    private String notes;
    private LocalDateTime createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public Long getPreviousDiagnosisId() {
        return previousDiagnosisId;
    }

    public void setPreviousDiagnosisId(Long previousDiagnosisId) {
        this.previousDiagnosisId = previousDiagnosisId;
    }

    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
