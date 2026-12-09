package com.teleprompter.persistence;

import com.teleprompter.decision.Priority;
import java.util.List;
import java.util.Objects;

public record PromptHistoryRecord(
        String roomId,
        String eventId,
        long seq,
        Priority priority,
        String finalScript,
        String actionAdvice,
        String triggerReason,
        String complianceStatus,
        List<String> hitBannedWords) {

    public PromptHistoryRecord {
        Objects.requireNonNull(roomId, "roomId must not be null");
        Objects.requireNonNull(eventId, "eventId must not be null");
        Objects.requireNonNull(priority, "priority must not be null");
        Objects.requireNonNull(finalScript, "finalScript must not be null");
        Objects.requireNonNull(actionAdvice, "actionAdvice must not be null");
        Objects.requireNonNull(triggerReason, "triggerReason must not be null");
        Objects.requireNonNull(complianceStatus, "complianceStatus must not be null");
        Objects.requireNonNull(hitBannedWords, "hitBannedWords must not be null");
        if (roomId.isBlank()) {
            throw new IllegalArgumentException("roomId must not be blank");
        }
        if (eventId.isBlank()) {
            throw new IllegalArgumentException("eventId must not be blank");
        }
        if (seq <= 0) {
            throw new IllegalArgumentException("seq must be > 0");
        }
        if (finalScript.isBlank()) {
            throw new IllegalArgumentException("finalScript must not be blank");
        }
        if (actionAdvice.isBlank()) {
            throw new IllegalArgumentException("actionAdvice must not be blank");
        }
        if (triggerReason.isBlank()) {
            throw new IllegalArgumentException("triggerReason must not be blank");
        }
        if (complianceStatus.isBlank()) {
            throw new IllegalArgumentException("complianceStatus must not be blank");
        }
        hitBannedWords = List.copyOf(hitBannedWords);
    }
}
