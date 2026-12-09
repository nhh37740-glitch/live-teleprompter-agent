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
    private final ConcurrentHashMap<String, CopyOnWriteArrayList<SseEmitter>>
            interactionEmittersByRoom = new ConcurrentHashMap<>();

    public SseEmitter subscribe(String roomId) {
        return registerEmitter(emittersByRoom, roomId);
    }

    public SseEmitter subscribeInteraction(String roomId) {
        return registerEmitter(interactionEmittersByRoom, roomId);
    }

    public void publish(String roomId, PromptOutPayload payload) {
        sendEvent(emittersByRoom, roomId, payload.eventId(), "teleprompter", payload);
    }

    public void publishInteraction(String roomId, InteractionStreamPayload payload) {
        sendEvent(interactionEmittersByRoom, roomId, payload.eventId(), "interaction", payload);
    }

    private SseEmitter registerEmitter(
            ConcurrentHashMap<String, CopyOnWriteArrayList<SseEmitter>> registry, String roomId) {
        Objects.requireNonNull(roomId, "roomId must not be null");
        if (roomId.isBlank()) {
            throw new IllegalArgumentException("roomId must not be blank");
        }
        SseEmitter emitter = new SseEmitter(0L);
        registry.computeIfAbsent(roomId, ignored -> new CopyOnWriteArrayList<>()).add(emitter);

        Runnable cleanup = () -> removeEmitter(registry, roomId, emitter);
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

    private void sendEvent(
            ConcurrentHashMap<String, CopyOnWriteArrayList<SseEmitter>> registry,
            String roomId,
            String eventId,
            String eventName,
            Object payload) {
        List<SseEmitter> emitters = registry.get(roomId);
        if (emitters == null || emitters.isEmpty()) {
            return;
        }
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event().id(eventId).name(eventName).data(payload));
            } catch (IOException | IllegalStateException ex) {
                log.debug(
                        "Removing disconnected {} SSE emitter for roomId={}",
                        eventName,
                        roomId,
                        ex);
                removeEmitter(registry, roomId, emitter);
                emitter.complete();
            }
        }
    }

    private void removeEmitter(
            ConcurrentHashMap<String, CopyOnWriteArrayList<SseEmitter>> registry,
            String roomId,
            SseEmitter emitter) {
        registry.computeIfPresent(
                roomId,
                (key, list) -> {
                    list.remove(emitter);
                    return list.isEmpty() ? null : list;
                });
    }
}
