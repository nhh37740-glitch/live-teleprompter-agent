package com.teleprompter.promptgen;

import com.teleprompter.decision.Priority;
import java.util.Objects;

public record DraftPrompt(
        Priority priority,
        String suggestedScript,
        String actionAdvice,
        String triggerReason) {

    public DraftPrompt {
        Objects.requireNonNull(priority, "priority must not be null");
        Objects.requireNonNull(suggestedScript, "suggestedScript must not be null");
        Objects.requireNonNull(actionAdvice, "actionAdvice must not be null");
        Objects.requireNonNull(triggerReason, "triggerReason must not be null");
        if (suggestedScript.isBlank()) {
            throw new IllegalArgumentException("suggestedScript must not be blank");
        }
        if (actionAdvice.isBlank()) {
            throw new IllegalArgumentException("actionAdvice must not be blank");
        }
        if (triggerReason.isBlank()) {
            throw new IllegalArgumentException("triggerReason must not be blank");
        }
    }
}
