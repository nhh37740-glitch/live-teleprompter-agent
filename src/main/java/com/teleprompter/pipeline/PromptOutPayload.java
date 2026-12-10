package com.teleprompter.pipeline;

import com.teleprompter.decision.Priority;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
        Instant createdAt,
        String draftScript,
        Map<String, String> complianceReplacements,
        List<String> matchedSellingPoints,
        String decisionSource) {

    public PromptOutPayload(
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
        this(
                roomId,
                eventId,
                seq,
                priority,
                finalScript,
                actionAdvice,
                triggerReason,
                complianceStatus,
                hitBannedWords,
                createdAt,
                finalScript,
                Map.of(),
                List.of(),
                "");
    }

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
        draftScript = (draftScript == null || draftScript.isBlank()) ? finalScript : draftScript;
        if (complianceReplacements == null || complianceReplacements.isEmpty()) {
            complianceReplacements = Map.of();
        } else {
            Map<String, String> copy = new LinkedHashMap<>();
            for (Map.Entry<String, String> entry : complianceReplacements.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    copy.put(entry.getKey(), entry.getValue());
                }
            }
            complianceReplacements = Collections.unmodifiableMap(copy);
        }
        matchedSellingPoints =
                matchedSellingPoints == null
                        ? List.of()
                        : matchedSellingPoints.stream()
                                .filter(item -> item != null && !item.isBlank())
                                .toList();
        decisionSource = decisionSource == null ? "" : decisionSource;
    }
}
