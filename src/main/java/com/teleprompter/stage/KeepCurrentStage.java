package com.teleprompter.stage;

import java.util.Objects;

public record KeepCurrentStage(
        LiveStage currentStage,
        String guidance,
        StageScore score) implements StageAdvice {

    public KeepCurrentStage {
        Objects.requireNonNull(currentStage, "currentStage must not be null");
        Objects.requireNonNull(guidance, "guidance must not be null");
        Objects.requireNonNull(score, "score must not be null");
        if (guidance.isBlank()) {
            throw new IllegalArgumentException("guidance must not be blank");
        }
    }
}
