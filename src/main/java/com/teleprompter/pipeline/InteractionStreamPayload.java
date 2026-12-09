package com.teleprompter.pipeline;

import java.time.Instant;
import java.util.Objects;

public record InteractionStreamPayload(
        String roomId,
        String eventId,
        long seq,
        InteractionOutPayload interaction,
        Instant analyzedAt) {

    public InteractionStreamPayload {
        Objects.requireNonNull(roomId, "roomId must not be null");
        Objects.requireNonNull(eventId, "eventId must not be null");
        Objects.requireNonNull(interaction, "interaction must not be null");
        Objects.requireNonNull(analyzedAt, "analyzedAt must not be null");
    }
}
