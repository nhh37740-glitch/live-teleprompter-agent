package com.teleprompter.pipeline;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Component
public class SseHub {

    private static final Logger log = LoggerFactory.getLogger(SseHub.class);

    private final ConcurrentHashMap<String, CopyOnWriteArrayList<SseEmitter>> emittersByRoom =
            new ConcurrentHashMap<>();

    public SseEmitter subscribe(String roomId) {
        Objects.requireNonNull(roomId, "roomId must not be null");
        if (roomId.isBlank()) {
            throw new IllegalArgumentException("roomId must not be blank");
        }
        SseEmitter emitter = new SseEmitter(0L);
        emittersByRoom
                .computeIfAbsent(roomId, ignored -> new CopyOnWriteArrayList<>())
                .add(emitter);

        Runnable cleanup = () -> removeEmitter(roomId, emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(
                () -> {
                    cleanup.run();
                    emitter.complete();
                });
        emitter.onError(ex -> cleanup.run());
        try {
            emitter.send(SseEmitter.event().comment("connected"));
        } catch (IOException ex) {
            cleanup.run();
            emitter.completeWithError(ex);
        }
        return emitter;
    }

    public void publish(String roomId, PromptOutPayload payload) {
        List<SseEmitter> emitters = emittersByRoom.get(roomId);
        if (emitters == null || emitters.isEmpty()) {
            return;
        }
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(
                        SseEmitter.event()
                                .id(payload.eventId())
                                .name("teleprompter")
                                .data(payload));
            } catch (IOException | IllegalStateException ex) {
                log.debug("Removing disconnected SSE emitter for roomId={}", roomId, ex);
                removeEmitter(roomId, emitter);
                emitter.complete();
            }
        }
    }

    private void removeEmitter(String roomId, SseEmitter emitter) {
        emittersByRoom.computeIfPresent(
                roomId,
                (key, list) -> {
                    list.remove(emitter);
                    return list.isEmpty() ? null : list;
                });
    }
}
