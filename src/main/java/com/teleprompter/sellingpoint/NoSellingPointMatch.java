package com.teleprompter.sellingpoint;

import java.util.Objects;

public record NoSellingPointMatch(String reason) implements SellingPointMatch {

    public NoSellingPointMatch {
        Objects.requireNonNull(reason, "reason must not be null");
        if (reason.isBlank()) {
            throw new IllegalArgumentException("reason must not be blank");
        }
    }
}
