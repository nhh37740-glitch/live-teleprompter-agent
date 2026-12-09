package com.teleprompter.sellingpoint;

import java.math.BigDecimal;
import java.util.Objects;

public record Price(BigDecimal amount) {

    public Price {
        Objects.requireNonNull(amount, "amount must not be null");
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("amount must be > 0");
        }
    }
}
