package com.teleprompter.pipeline;

import java.util.Objects;

public record EventEnvelope<T>(LiveEventId eventId, T payload) {

    public EventEnvelope {
        Objects.requireNonNull(eventId, "eventId must not be null");
        Objects.requireNonNull(payload, "payload must not be null");
    }
}
