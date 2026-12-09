package com.teleprompter.decision;

import java.util.Objects;

public record LiveAdvice(
        AdviceSource source,
        Priority priority,
        PriorityScore score,
        String topic,
        String material,
        String triggerReason) {

    public LiveAdvice {
        Objects.requireNonNull(source, "source must not be null");
        Objects.requireNonNull(priority, "priority must not be null");
        Objects.requireNonNull(score, "score must not be null");
        Objects.requireNonNull(topic, "topic must not be null");
        Objects.requireNonNull(material, "material must not be null");
        Objects.requireNonNull(triggerReason, "triggerReason must not be null");
        if (topic.isBlank()) {
            throw new IllegalArgumentException("topic must not be blank");
        }
        if (material.isBlank()) {
            throw new IllegalArgumentException("material must not be blank");
        }
        if (triggerReason.isBlank()) {
            throw new IllegalArgumentException("triggerReason must not be blank");
        }
    }
}
