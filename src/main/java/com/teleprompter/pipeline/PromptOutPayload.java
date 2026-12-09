package com.teleprompter.pipeline;

import com.teleprompter.decision.Priority;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

public record PromptOutPayload(
        String roomId,
        String eventId,
        long seq,
        Priority priority,
        String finalScript,
        String actionAdvice,
        String triggerReason,
        String complianceStatus,
        List<String> hitBannedWords,
        Instant createdAt) {

    public PromptOutPayload {
        Objects.requireNonNull(roomId, "roomId must not be null");
        Objects.requireNonNull(eventId, "eventId must not be null");
        Objects.requireNonNull(priority, "priority must not be null");
        Objects.requireNonNull(finalScript, "finalScript must not be null");
        Objects.requireNonNull(actionAdvice, "actionAdvice must not be null");
        Objects.requireNonNull(triggerReason, "triggerReason must not be null");
        Objects.requireNonNull(complianceStatus, "complianceStatus must not be null");
        Objects.requireNonNull(hitBannedWords, "hitBannedWords must not be null");
        Objects.requireNonNull(createdAt, "createdAt must not be null");
        hitBannedWords = List.copyOf(hitBannedWords);
    }
}
