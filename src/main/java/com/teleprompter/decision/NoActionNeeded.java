package com.teleprompter.decision;

import java.util.Objects;

public record NoActionNeeded(String reason) implements DecisionResult {

    public NoActionNeeded {
        Objects.requireNonNull(reason, "reason must not be null");
        if (reason.isBlank()) {
            throw new IllegalArgumentException("reason must not be blank");
        }
    }
}
