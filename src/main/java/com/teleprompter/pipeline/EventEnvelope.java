package com.teleprompter.pipeline;

import java.util.Objects;

public record EventEnvelope<T>(LiveEventId eventId, T payload, long ingestedAtEpochMs) {

    public EventEnvelope(LiveEventId eventId, T payload) {
        this(eventId, payload, System.currentTimeMillis());
    }

    public EventEnvelope {
        Objects.requireNonNull(eventId, "eventId must not be null");
        Objects.requireNonNull(payload, "payload must not be null");
        if (ingestedAtEpochMs <= 0L) {
            ingestedAtEpochMs = System.currentTimeMillis();
        }
    }

    public <R> EventEnvelope<R> withPayload(R nextPayload) {
        return new EventEnvelope<>(eventId, nextPayload, ingestedAtEpochMs);
    }
}
