package com.teleprompter.interaction;

import java.util.Objects;

public record HotQuestion(String text, int count) {

    public HotQuestion {
        Objects.requireNonNull(text, "text must not be null");
        if (text.isBlank()) {
            throw new IllegalArgumentException("text must not be blank");
        }
        if (count < 1) {
            throw new IllegalArgumentException("count must be >= 1");
        }
    }
}
