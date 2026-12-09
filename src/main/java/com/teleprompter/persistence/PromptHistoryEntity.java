package com.teleprompter.persistence;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("prompt_history")
public class PromptHistoryEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String roomId;
    private String eventId;
    private Long seq;
    private String priority;
    private String finalScript;
    private String actionAdvice;
    private String triggerReason;
    private String complianceStatus;
    private String hitBannedWords;
    private LocalDateTime createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getRoomId() {
        return roomId;
    }

    public void setRoomId(String roomId) {
        this.roomId = roomId;
    }

    public String getEventId() {
        return eventId;
    }

    public void setEventId(String eventId) {
        this.eventId = eventId;
    }

    public Long getSeq() {
        return seq;
    }

    public void setSeq(Long seq) {
        this.seq = seq;
    }

    public String getPriority() {
        return priority;
    }

    public void setPriority(String priority) {
        this.priority = priority;
    }

    public String getFinalScript() {
        return finalScript;
    }

    public void setFinalScript(String finalScript) {
        this.finalScript = finalScript;
    }

    public String getActionAdvice() {
        return actionAdvice;
    }

    public void setActionAdvice(String actionAdvice) {
        this.actionAdvice = actionAdvice;
    }

    public String getTriggerReason() {
        return triggerReason;
    }

    public void setTriggerReason(String triggerReason) {
        this.triggerReason = triggerReason;
    }

    public String getComplianceStatus() {
        return complianceStatus;
    }

    public void setComplianceStatus(String complianceStatus) {
        this.complianceStatus = complianceStatus;
    }

    public String getHitBannedWords() {
        return hitBannedWords;
    }

    public void setHitBannedWords(String hitBannedWords) {
        this.hitBannedWords = hitBannedWords;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
