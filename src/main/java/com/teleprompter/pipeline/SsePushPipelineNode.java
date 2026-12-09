package com.teleprompter.pipeline;

import com.fasterxml.jackson.core.type.TypeReference;
import java.util.Objects;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class SsePushPipelineNode {

    private static final TypeReference<EventEnvelope<PromptOutPayload>> PROMPT_ENVELOPE_TYPE =
            new TypeReference<>() {};

    private final SseHub sseHub;
    private final EnvelopeJsonCodec codec;

    public SsePushPipelineNode(SseHub sseHub, EnvelopeJsonCodec codec) {
        this.sseHub = Objects.requireNonNull(sseHub, "sseHub must not be null");
        this.codec = Objects.requireNonNull(codec, "codec must not be null");
    }

    @KafkaListener(
            topics = KafkaTopics.LIVE_PROMPT_OUT,
            groupId = "${teleprompter.sse.consumer-group:sse-group}")
    public void onPrompt(String message) {
        EventEnvelope<PromptOutPayload> envelope =
                codec.readEnvelope(message, PROMPT_ENVELOPE_TYPE);
        sseHub.publish(envelope.eventId().roomId(), envelope.payload());
    }
}
