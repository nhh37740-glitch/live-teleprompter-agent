package com.teleprompter.sellingpoint;

import java.util.Objects;

public record MatchedSellingPoint(SellingPoint point) implements SellingPointMatch {

    public MatchedSellingPoint {
        Objects.requireNonNull(point, "point must not be null");
    }
}
