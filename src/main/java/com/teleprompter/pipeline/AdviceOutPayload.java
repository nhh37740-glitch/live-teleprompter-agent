package com.teleprompter.pipeline;

import com.teleprompter.decision.AdviceSource;
import com.teleprompter.decision.LiveAdvice;
import java.util.Objects;

public record AdviceOutPayload(
        AdviceSource source, boolean hasAdvice, LiveAdvice advice, String noAdviceReason) {

    public AdviceOutPayload {
        Objects.requireNonNull(source, "source must not be null");
        if (hasAdvice) {
            Objects.requireNonNull(advice, "advice must not be null when hasAdvice is true");
            if (advice.source() != source) {
                throw new IllegalArgumentException("advice.source must match source");
            }
        } else {
            if (advice != null) {
                throw new IllegalArgumentException("advice must be null when hasAdvice is false");
            }
            if (noAdviceReason == null || noAdviceReason.isBlank()) {
                throw new IllegalArgumentException(
                        "noAdviceReason must not be blank when hasAdvice is false");
            }
        }
    }

    public static AdviceOutPayload of(LiveAdvice advice) {
        Objects.requireNonNull(advice, "advice must not be null");
        return new AdviceOutPayload(advice.source(), true, advice, null);
    }

    public static AdviceOutPayload noAdvice(AdviceSource source, String reason) {
        return new AdviceOutPayload(source, false, null, reason);
    }
}
