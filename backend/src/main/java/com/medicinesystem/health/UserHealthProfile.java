package com.medicinesystem.health;

public class UserHealthProfile {
    private Long id;
    private String userId;
    private String userName;
    private String symptomsHistory;
    private String syndromesHistory;
    private String recommendedArticles;
    private String createdAt;
    private String updatedAt;
    private String lastVisitAt;
    private String role;
    private String password;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }
    public String getUserName() { return userName; }
    public void setUserName(String userName) { this.userName = userName; }
    public String getSymptomsHistory() { return symptomsHistory; }
    public void setSymptomsHistory(String symptomsHistory) { this.symptomsHistory = symptomsHistory; }
    public String getSyndromesHistory() { return syndromesHistory; }
    public void setSyndromesHistory(String syndromesHistory) { this.syndromesHistory = syndromesHistory; }
    public String getRecommendedArticles() { return recommendedArticles; }
    public void setRecommendedArticles(String recommendedArticles) { this.recommendedArticles = recommendedArticles; }
    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }
    public String getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(String updatedAt) { this.updatedAt = updatedAt; }
    public String getLastVisitAt() { return lastVisitAt; }
    public void setLastVisitAt(String lastVisitAt) { this.lastVisitAt = lastVisitAt; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
}