package com.teleprompter.decision;

public record PriorityScore(int value) {

    public PriorityScore {
        if (value < 0 || value > 100) {
            throw new IllegalArgumentException("priorityScore must be in [0, 100]");
        }
    }
}
