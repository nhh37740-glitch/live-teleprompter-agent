package com.teleprompter.sellingpoint;

public record MatchScore(int value) {

    public MatchScore {
        if (value < 0 || value > 100) {
            throw new IllegalArgumentException("matchScore must be in [0, 100]");
        }
    }
}
