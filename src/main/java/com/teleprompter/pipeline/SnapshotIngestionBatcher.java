package com.teleprompter.pipeline;

import jakarta.annotation.PreDestroy;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@EnableConfigurationProperties(SnapshotBatchWindowProperties.class)
public class SnapshotIngestionBatcher {

    private static final Logger log = LoggerFactory.getLogger(SnapshotIngestionBatcher.class);

    private final KafkaEventPublisher publisher;
    private final SnapshotBatchWindowProperties properties;
    private final ConcurrentHashMap<String, PendingWindow> pendingWindows =
            new ConcurrentHashMap<>();
    private final AtomicLong generationCounter = new AtomicLong();
    private final ScheduledExecutorService scheduler =
            Executors.newSingleThreadScheduledExecutor(
                    runnable -> {
                        Thread thread = new Thread(runnable, "snapshot-ingestion-batcher");
                        thread.setDaemon(true);
                        return thread;
                    });

    public SnapshotIngestionBatcher(
            KafkaEventPublisher publisher, SnapshotBatchWindowProperties properties) {
        this.publisher = Objects.requireNonNull(publisher, "publisher must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
    }

    public int getBatchWindowSeconds() {
        return properties.getBatchWindowSeconds();
    }

    public boolean submit(EventEnvelope<SnapshotPayload> envelope, boolean immediateFlush) {
        Objects.requireNonNull(envelope, "envelope must not be null");
        String roomId = envelope.eventId().roomId();
        int windowSeconds = properties.getBatchWindowSeconds();

        if (immediateFlush || windowSeconds <= 0) {
            AtomicReference<EventEnvelope<SnapshotPayload>> toPublish =
                    new AtomicReference<>(envelope);
            pendingWindows.compute(
                    roomId,
                    (key, existing) -> {
                        if (existing != null) {
                            existing.future().cancel(false);
                            if (envelope.eventId().seq()
                                    < existing.latestEnvelope().eventId().seq()) {
                                toPublish.set(existing.latestEnvelope());
                            }
                        }
                        return null;
                    });
            publisher.publish(KafkaTopics.LIVE_SNAPSHOT_IN, toPublish.get());
            return true;
        }

        pendingWindows.compute(
                roomId,
                (key, existing) -> {
                    if (existing == null) {
                        long generation = generationCounter.incrementAndGet();
                        ScheduledFuture<?> future =
                                scheduler.schedule(
                                        () -> flushScheduled(roomId, generation),
                                        windowSeconds,
                                        TimeUnit.SECONDS);
                        return new PendingWindow(generation, envelope, future);
                    }
                    if (envelope.eventId().seq() >= existing.latestEnvelope().eventId().seq()) {
                        return new PendingWindow(
                                existing.generation(), envelope, existing.future());
                    }
                    return existing;
                });

        log.debug(
                "Buffered snapshot in {}s ingestion window for roomId={}, eventId={}, seq={}",
                windowSeconds,
                roomId,
                envelope.eventId().eventId(),
                envelope.eventId().seq());
        return false;
    }

    private void flushScheduled(String roomId, long expectedGeneration) {
        AtomicReference<EventEnvelope<SnapshotPayload>> toPublish = new AtomicReference<>();
        pendingWindows.computeIfPresent(
                roomId,
                (key, existing) -> {
                    if (existing.generation() != expectedGeneration) {
                        return existing;
                    }
                    toPublish.set(existing.latestEnvelope());
                    return null;
                });
        EventEnvelope<SnapshotPayload> envelope = toPublish.get();
        if (envelope == null) {
            return;
        }
        try {
            publisher.publish(KafkaTopics.LIVE_SNAPSHOT_IN, envelope);
            log.info(
                    "ingestion_batch_flushed roomId={} eventId={} seq={} messages={}",
                    envelope.eventId().roomId(),
                    envelope.eventId().eventId(),
                    envelope.eventId().seq(),
                    envelope.payload().messages().size());
        } catch (RuntimeException ex) {
            log.warn(
                    "Failed to flush buffered snapshot for roomId={}, eventId={}, seq={}: {}",
                    envelope.eventId().roomId(),
                    envelope.eventId().eventId(),
                    envelope.eventId().seq(),
                    ex.getMessage());
        }
    }

    @PreDestroy
    void shutdown() {
        for (PendingWindow window : pendingWindows.values()) {
            window.future().cancel(false);
        }
        pendingWindows.clear();
        scheduler.shutdownNow();
    }

    private record PendingWindow(
            long generation,
            EventEnvelope<SnapshotPayload> latestEnvelope,
            ScheduledFuture<?> future) {}
}
