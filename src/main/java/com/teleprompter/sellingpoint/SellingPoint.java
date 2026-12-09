package com.teleprompter.sellingpoint;

import java.util.Objects;

public record SellingPoint(
        String topic,
        String feature,
        String benefit,
        String triggerReason,
        MatchScore score) {

    public SellingPoint {
        Objects.requireNonNull(topic, "topic must not be null");
        Objects.requireNonNull(feature, "feature must not be null");
        Objects.requireNonNull(benefit, "benefit must not be null");
        Objects.requireNonNull(triggerReason, "triggerReason must not be null");
        Objects.requireNonNull(score, "score must not be null");
        if (topic.isBlank()) {
            throw new IllegalArgumentException("topic must not be blank");
        }
        if (feature.isBlank()) {
            throw new IllegalArgumentException("feature must not be blank");
        }
        if (benefit.isBlank()) {
            throw new IllegalArgumentException("benefit must not be blank");
        }
        if (triggerReason.isBlank()) {
            throw new IllegalArgumentException("triggerReason must not be blank");
        }
    }
}
