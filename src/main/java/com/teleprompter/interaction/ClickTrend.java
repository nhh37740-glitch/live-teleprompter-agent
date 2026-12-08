package com.teleprompter.interaction;

import java.util.Objects;

public sealed interface ClickTrend permits ClickTrend.Flat, ClickTrend.Changed {

    record Flat() implements ClickTrend {
    }

    record Changed(Direction direction, Rate delta) implements ClickTrend {

        public Changed {
            Objects.requireNonNull(direction, "direction must not be null");
            Objects.requireNonNull(delta, "delta must not be null");
            if (delta.value() <= 0.0) {
                throw new IllegalArgumentException("delta must be > 0.0");
            }
        }
    }
}
