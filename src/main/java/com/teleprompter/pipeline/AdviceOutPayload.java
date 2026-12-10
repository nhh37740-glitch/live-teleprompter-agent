package com.teleprompter.pipeline;

import com.teleprompter.decision.AdviceSource;
import com.teleprompter.decision.LiveAdvice;
import java.util.List;
import java.util.Objects;

public record AdviceOutPayload(
        AdviceSource source,
        boolean hasAdvice,
        LiveAdvice advice,
        String cooldownKey,
        String noAdviceReason,
        List<AdviceCandidate> candidates) {

    public AdviceOutPayload(
            AdviceSource source,
            boolean hasAdvice,
            LiveAdvice advice,
            String cooldownKey,
            String noAdviceReason) {
        this(
                source,
                hasAdvice,
                advice,
                cooldownKey,
                noAdviceReason,
                hasAdvice && advice != null && cooldownKey != null
                        ? List.of(new AdviceCandidate(advice, cooldownKey))
                        : List.of());
    }

    public AdviceOutPayload {
        Objects.requireNonNull(source, "source must not be null");
        if (hasAdvice) {
            Objects.requireNonNull(advice, "advice must not be null when hasAdvice is true");
            if (advice.source() != source) {
                throw new IllegalArgumentException("advice.source must match source");
            }
            if (cooldownKey == null || cooldownKey.isBlank()) {
                throw new IllegalArgumentException(
                        "cooldownKey must not be blank when hasAdvice is true");
            }
            if (candidates == null || candidates.isEmpty()) {
                candidates = List.of(new AdviceCandidate(advice, cooldownKey));
            } else {
                candidates = List.copyOf(candidates);
                for (AdviceCandidate candidate : candidates) {
                    Objects.requireNonNull(candidate, "candidate must not be null");
                    if (candidate.advice().source() != source) {
                        throw new IllegalArgumentException(
                                "candidate advice.source must match source");
                    }
                }
            }
        } else {
            if (advice != null) {
                throw new IllegalArgumentException("advice must be null when hasAdvice is false");
            }
            if (cooldownKey != null) {
                throw new IllegalArgumentException(
                        "cooldownKey must be null when hasAdvice is false");
            }
            if (noAdviceReason == null || noAdviceReason.isBlank()) {
                throw new IllegalArgumentException(
                        "noAdviceReason must not be blank when hasAdvice is false");
            }
            candidates = List.of();
        }
    }

    public List<AdviceCandidate> effectiveCandidates() {
        if (!hasAdvice) {
            return List.of();
        }
        if (candidates != null && !candidates.isEmpty()) {
            return candidates;
        }
        return List.of(new AdviceCandidate(advice, cooldownKey));
    }

    public static AdviceOutPayload of(LiveAdvice advice, String cooldownKey) {
        Objects.requireNonNull(advice, "advice must not be null");
        return new AdviceOutPayload(
                advice.source(),
                true,
                advice,
                cooldownKey,
                null,
                List.of(new AdviceCandidate(advice, cooldownKey)));
    }

    public static AdviceOutPayload ofCandidates(
            AdviceSource source, List<AdviceCandidate> candidates) {
        Objects.requireNonNull(source, "source must not be null");
        Objects.requireNonNull(candidates, "candidates must not be null");
        if (candidates.isEmpty()) {
            throw new IllegalArgumentException("candidates must not be empty");
        }
        AdviceCandidate primary = candidates.getFirst();
        return new AdviceOutPayload(
                source,
                true,
                primary.advice(),
                primary.cooldownKey(),
                null,
                List.copyOf(candidates));
    }

    public static AdviceOutPayload noAdvice(AdviceSource source, String reason) {
        return new AdviceOutPayload(source, false, null, null, reason, List.of());
    }

    public record AdviceCandidate(LiveAdvice advice, String cooldownKey) {

        public AdviceCandidate {
            Objects.requireNonNull(advice, "advice must not be null");
            if (cooldownKey == null || cooldownKey.isBlank()) {
                throw new IllegalArgumentException("cooldownKey must not be blank");
            }
        }
    }
}
