package com.medicinesystem.chat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Redis 中保存的多轮问诊状态（用于追踪与抑制幻觉的约束输入）。
 */
public class RagSessionState {
    private String userId;
    private int turn = 0;

    private final List<String> confirmedSymptoms = new ArrayList<>();
    private final List<String> askedSymptoms = new ArrayList<>();

    private final Map<String, Double> syndromeScores = new LinkedHashMap<>();

    private final List<Map<String, String>> dialogHistory = new ArrayList<>();

    private String lastQuestion;

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public int getTurn() {
        return turn;
    }

    public void setTurn(int turn) {
        this.turn = turn;
    }

    public List<String> getConfirmedSymptoms() {
        return confirmedSymptoms;
    }

    public List<String> getAskedSymptoms() {
        return askedSymptoms;
    }

    public Map<String, Double> getSyndromeScores() {
        return syndromeScores;
    }

    public List<Map<String, String>> getDialogHistory() {
        return dialogHistory;
    }

    public String getLastQuestion() {
        return lastQuestion;
    }

    public void setLastQuestion(String lastQuestion) {
        this.lastQuestion = lastQuestion;
    }
}
