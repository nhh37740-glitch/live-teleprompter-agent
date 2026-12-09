package com.teleprompter.sellingpoint;

import java.util.Objects;

public record SkuId(String value) {

    public SkuId {
        Objects.requireNonNull(value, "skuId must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException("skuId must not be blank");
        }
    }
}
