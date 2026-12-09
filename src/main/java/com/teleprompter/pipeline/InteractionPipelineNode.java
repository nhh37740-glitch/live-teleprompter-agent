package com.teleprompter.pipeline;

import com.fasterxml.jackson.core.type.TypeReference;
import com.teleprompter.interaction.InteractionAnalyzer;
import com.teleprompter.interaction.InteractionResult;
import com.teleprompter.stage.LiveStatus;
import java.util.Objects;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

@Component
public class InteractionPipelineNode {

    private static final TypeReference<EventEnvelope<SnapshotPayload>> SNAPSHOT_ENVELOPE_TYPE =
            new TypeReference<>() {};

    private final InteractionAnalyzer interactionAnalyzer;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final EnvelopeJsonCodec codec;

    public InteractionPipelineNode(
            InteractionAnalyzer interactionAnalyzer,
            KafkaTemplate<String, String> kafkaTemplate,
            EnvelopeJsonCodec codec) {
        this.interactionAnalyzer =
                Objects.requireNonNull(interactionAnalyzer, "interactionAnalyzer must not be null");
        this.kafkaTemplate =
                Objects.requireNonNull(kafkaTemplate, "kafkaTemplate must not be null");
        this.codec = Objects.requireNonNull(codec, "codec must not be null");
    }

    @KafkaListener(topics = KafkaTopics.LIVE_SNAPSHOT_IN, groupId = "interaction-group")
    public void onSnapshot(String message) {
        EventEnvelope<SnapshotPayload> envelope =
                codec.readEnvelope(message, SNAPSHOT_ENVELOPE_TYPE);
        SnapshotPayload payload = envelope.payload();
        InteractionResult result = interactionAnalyzer.analyze(payload.toInteractionInput());
        LiveStatus liveStatus = payload.toLiveStatus();

        InteractionOutPayload outPayload =
                InteractionOutPayload.from(liveStatus.currentProductId(), liveStatus, result);
        EventEnvelope<InteractionOutPayload> outEnvelope =
                new EventEnvelope<>(envelope.eventId(), outPayload);
        kafkaTemplate.send(
                KafkaTopics.LIVE_INTERACTION_OUT,
                envelope.eventId().roomId(),
                codec.writeValue(outEnvelope));
    }
}
