package com.teleprompter.stage;

import java.util.Objects;

public record SwitchToNextStage(
        LiveStage currentStage,
        LiveStage nextStage,
        String reason,
        StageScore score) implements StageAdvice {

    public SwitchToNextStage {
        Objects.requireNonNull(currentStage, "currentStage must not be null");
        Objects.requireNonNull(nextStage, "nextStage must not be null");
        Objects.requireNonNull(reason, "reason must not be null");
        Objects.requireNonNull(score, "score must not be null");
        if (nextStage == currentStage) {
            throw new IllegalArgumentException("nextStage must differ from currentStage");
        }
        if (reason.isBlank()) {
            throw new IllegalArgumentException("reason must not be blank");
        }
    }
}
