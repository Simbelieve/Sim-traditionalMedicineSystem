package com.medicinesystem.payment.entity;

import java.time.LocalDateTime;

public class PayOrder {
    private Long id;
    private String userId;
    private Long diagnosisRequestId;
    private Long amountCent;
    private String currency;
    private String status;
    private String description;
    private String gatewayPayloadJson;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }

    public Long getDiagnosisRequestId() { return diagnosisRequestId; }
    public void setDiagnosisRequestId(Long diagnosisRequestId) { this.diagnosisRequestId = diagnosisRequestId; }

    public Long getAmountCent() { return amountCent; }
    public void setAmountCent(Long amountCent) { this.amountCent = amountCent; }

    public String getCurrency() { return currency; }
    public void setCurrency(String currency) { this.currency = currency; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getGatewayPayloadJson() { return gatewayPayloadJson; }
    public void setGatewayPayloadJson(String gatewayPayloadJson) { this.gatewayPayloadJson = gatewayPayloadJson; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
