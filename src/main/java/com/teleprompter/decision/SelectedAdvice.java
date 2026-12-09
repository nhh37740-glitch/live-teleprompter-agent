package com.teleprompter.decision;

import java.util.List;
import java.util.Objects;

public record SelectedAdvice(
        LiveAdvice winner,
        List<LiveAdvice> dropped,
        String arbitrationReason) implements DecisionResult {

    public SelectedAdvice {
        Objects.requireNonNull(winner, "winner must not be null");
        Objects.requireNonNull(dropped, "dropped must not be null");
        Objects.requireNonNull(arbitrationReason, "arbitrationReason must not be null");
        dropped = List.copyOf(dropped);
        if (arbitrationReason.isBlank()) {
            throw new IllegalArgumentException("arbitrationReason must not be blank");
        }
    }
}
