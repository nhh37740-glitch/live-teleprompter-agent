package com.teleprompter.pipeline;

import java.util.Objects;

public record LiveEventId(String roomId, String eventId, long seq) {

    public LiveEventId {
        Objects.requireNonNull(roomId, "roomId must not be null");
        Objects.requireNonNull(eventId, "eventId must not be null");
        if (roomId.isBlank()) {
            throw new IllegalArgumentException("roomId must not be blank");
        }
        if (eventId.isBlank()) {
            throw new IllegalArgumentException("eventId must not be blank");
        }
        if (seq <= 0) {
            throw new IllegalArgumentException("seq must be > 0");
        }
    }
}
