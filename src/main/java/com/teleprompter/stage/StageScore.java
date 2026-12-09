package com.teleprompter.stage;

public record StageScore(int value) {

    public StageScore {
        if (value < 0 || value > 100) {
            throw new IllegalArgumentException("stageScore must be in [0, 100]");
        }
    }
}
