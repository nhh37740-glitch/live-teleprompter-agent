package com.teleprompter.interaction;

public record Rate(double value) {

    public Rate {
        if (Double.isNaN(value) || value < 0.0 || value > 1.0) {
            throw new IllegalArgumentException("rate must be in [0.0, 1.0]");
        }
        if (value == 0.0) {
            value = 0.0;
        }
    }
}
