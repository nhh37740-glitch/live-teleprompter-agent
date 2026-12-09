package com.teleprompter.stage;

import java.util.Objects;

public record LiveStatus(
        LiveStage currentStage,
        int elapsedSeconds,
        int plannedSeconds,
        String currentProductId) {

    public LiveStatus {
        Objects.requireNonNull(currentStage, "currentStage must not be null");
        Objects.requireNonNull(currentProductId, "currentProductId must not be null");
        if (elapsedSeconds < 0) {
            throw new IllegalArgumentException("elapsedSeconds must be >= 0");
        }
        if (plannedSeconds <= 0) {
            throw new IllegalArgumentException("plannedSeconds must be > 0");
        }
        if (currentProductId.isBlank()) {
            throw new IllegalArgumentException("currentProductId must not be blank");
        }
    }
}
