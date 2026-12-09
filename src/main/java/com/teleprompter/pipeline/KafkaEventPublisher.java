package com.teleprompter.pipeline;

import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

@Component
public class KafkaEventPublisher {

    private static final long SEND_TIMEOUT_SECONDS = 5L;

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final EnvelopeJsonCodec codec;

    public KafkaEventPublisher(
            KafkaTemplate<String, String> kafkaTemplate, EnvelopeJsonCodec codec) {
        this.kafkaTemplate =
                Objects.requireNonNull(kafkaTemplate, "kafkaTemplate must not be null");
        this.codec = Objects.requireNonNull(codec, "codec must not be null");
    }

    public <T> void publish(String topic, EventEnvelope<T> envelope) {
        Objects.requireNonNull(topic, "topic must not be null");
        Objects.requireNonNull(envelope, "envelope must not be null");
        String key = envelope.eventId().roomId();
        String payload = codec.writeValue(envelope);
        try {
            kafkaTemplate.send(topic, key, payload).get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while publishing to topic " + topic, ex);
        } catch (ExecutionException | TimeoutException ex) {
            throw new IllegalStateException("Failed to publish message to topic " + topic, ex);
        }
    }
}
