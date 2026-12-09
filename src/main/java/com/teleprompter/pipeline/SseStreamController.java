package com.teleprompter.pipeline;

import java.util.Objects;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/live/stream")
public class SseStreamController {

    private final SseHub sseHub;

    public SseStreamController(SseHub sseHub) {
        this.sseHub = Objects.requireNonNull(sseHub, "sseHub must not be null");
    }

    @GetMapping(value = "/{roomId}", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@PathVariable String roomId) {
        return sseHub.subscribe(roomId);
    }

    @GetMapping(value = "/{roomId}/interaction", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamInteraction(@PathVariable String roomId) {
        return sseHub.subscribeInteraction(roomId);
    }
}
