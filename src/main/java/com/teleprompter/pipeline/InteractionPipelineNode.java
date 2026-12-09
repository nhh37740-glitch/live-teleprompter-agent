package com.teleprompter.pipeline;

import com.fasterxml.jackson.core.type.TypeReference;
import com.teleprompter.interaction.InteractionAnalyzer;
import com.teleprompter.interaction.InteractionResult;
import com.teleprompter.stage.LiveStatus;
import java.time.Instant;
import java.util.Objects;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class InteractionPipelineNode {

    private static final TypeReference<EventEnvelope<SnapshotPayload>> SNAPSHOT_ENVELOPE_TYPE =
            new TypeReference<>() {};

    private final InteractionAnalyzer interactionAnalyzer;
    private final KafkaEventPublisher publisher;
    private final EnvelopeJsonCodec codec;
    private final PipelineMetrics metrics;
    private final SseHub sseHub;

    public InteractionPipelineNode(
            InteractionAnalyzer interactionAnalyzer,
            KafkaEventPublisher publisher,
            EnvelopeJsonCodec codec,
            PipelineMetrics metrics,
            SseHub sseHub) {
        this.interactionAnalyzer =
                Objects.requireNonNull(interactionAnalyzer, "interactionAnalyzer must not be null");
        this.publisher = Objects.requireNonNull(publisher, "publisher must not be null");
        this.codec = Objects.requireNonNull(codec, "codec must not be null");
        this.metrics = Objects.requireNonNull(metrics, "metrics must not be null");
        this.sseHub = Objects.requireNonNull(sseHub, "sseHub must not be null");
    }

    @KafkaListener(topics = KafkaTopics.LIVE_SNAPSHOT_IN, groupId = "interaction-group")
    public void onSnapshot(String message) {
        long startNanos = System.nanoTime();
        try {
            EventEnvelope<SnapshotPayload> envelope =
                    codec.readEnvelope(message, SNAPSHOT_ENVELOPE_TYPE);
            SnapshotPayload payload = envelope.payload();
            InteractionResult result = interactionAnalyzer.analyze(payload.toInteractionInput());
            LiveStatus liveStatus = payload.toLiveStatus();

            InteractionOutPayload outPayload =
                    InteractionOutPayload.from(liveStatus.currentProductId(), liveStatus, result);
            EventEnvelope<InteractionOutPayload> outEnvelope = envelope.withPayload(outPayload);
            publisher.publish(KafkaTopics.LIVE_INTERACTION_OUT, outEnvelope);

            LiveEventId eventId = envelope.eventId();
            sseHub.publishInteraction(
                    eventId.roomId(),
                    new InteractionStreamPayload(
                            eventId.roomId(),
                            eventId.eventId(),
                            eventId.seq(),
                            outPayload,
                            Instant.now()));
        } finally {
            metrics.recordNodeLatency(
                    PipelineMetrics.NODE_INTERACTION, System.nanoTime() - startNanos);
        }
    }
}
