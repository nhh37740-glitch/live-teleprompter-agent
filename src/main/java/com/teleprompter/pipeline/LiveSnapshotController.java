package com.teleprompter.pipeline;

import com.teleprompter.stage.LiveStage;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/live/snapshots")
public class LiveSnapshotController {

    private final SnapshotIngestionBatcher batcher;

    public LiveSnapshotController(SnapshotIngestionBatcher batcher) {
        this.batcher = Objects.requireNonNull(batcher, "batcher must not be null");
    }

    public record SnapshotRequest(
            String roomId,
            String eventId,
            long seq,
            List<String> messages,
            int onlineUsers,
            String clickTrendDirection,
            double clickTrendDelta,
            double conversionRate,
            LiveStage currentStage,
            int elapsedSeconds,
            int plannedSeconds,
            String currentProductId) {}

    @GetMapping("/config")
    public Map<String, Integer> config() {
        return Map.of("batchWindowSeconds", batcher.getBatchWindowSeconds());
    }

    @PostMapping
    public ResponseEntity<LiveEventId> ingest(
            @RequestBody SnapshotRequest request,
            @RequestParam(name = "flush", defaultValue = "false") boolean flush) {
        Objects.requireNonNull(request, "request must not be null");
        String resolvedEventId =
                (request.eventId() == null || request.eventId().isBlank())
                        ? UUID.randomUUID().toString()
                        : request.eventId();
        LiveEventId eventId = new LiveEventId(request.roomId(), resolvedEventId, request.seq());
        SnapshotPayload payload =
                new SnapshotPayload(
                        request.messages() == null ? List.of() : List.copyOf(request.messages()),
                        request.onlineUsers(),
                        request.clickTrendDirection(),
                        request.clickTrendDelta(),
                        request.conversionRate(),
                        request.currentStage(),
                        request.elapsedSeconds(),
                        request.plannedSeconds(),
                        request.currentProductId());
        payload.toInteractionInput();
        payload.toLiveStatus();

        EventEnvelope<SnapshotPayload> envelope = new EventEnvelope<>(eventId, payload);
        batcher.submit(envelope, flush);
        return ResponseEntity.accepted().body(eventId);
    }

    @ExceptionHandler({IllegalArgumentException.class, NullPointerException.class})
    public ResponseEntity<Map<String, String>> handleInvalidInput(RuntimeException ex) {
        String message = ex.getMessage() == null ? "Invalid snapshot request" : ex.getMessage();
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", message));
    }
}
