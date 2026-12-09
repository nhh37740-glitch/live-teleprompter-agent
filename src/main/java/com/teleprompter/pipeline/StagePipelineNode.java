package com.teleprompter.pipeline;

import com.fasterxml.jackson.core.type.TypeReference;
import com.teleprompter.decision.AdviceSource;
import com.teleprompter.decision.LiveAdvice;
import com.teleprompter.decision.Priority;
import com.teleprompter.decision.PriorityScore;
import com.teleprompter.stage.KeepCurrentStage;
import com.teleprompter.stage.LiveStage;
import com.teleprompter.stage.StageAdvice;
import com.teleprompter.stage.StageEngine;
import com.teleprompter.stage.StageScore;
import com.teleprompter.stage.SwitchToNextStage;
import java.util.Objects;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

@Component
public class StagePipelineNode {

    private static final TypeReference<EventEnvelope<InteractionOutPayload>>
            INTERACTION_ENVELOPE_TYPE = new TypeReference<>() {};

    private final StageEngine stageEngine;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final EnvelopeJsonCodec codec;

    public StagePipelineNode(
            StageEngine stageEngine,
            KafkaTemplate<String, String> kafkaTemplate,
            EnvelopeJsonCodec codec) {
        this.stageEngine = Objects.requireNonNull(stageEngine, "stageEngine must not be null");
        this.kafkaTemplate =
                Objects.requireNonNull(kafkaTemplate, "kafkaTemplate must not be null");
        this.codec = Objects.requireNonNull(codec, "codec must not be null");
    }

    @KafkaListener(topics = KafkaTopics.LIVE_INTERACTION_OUT, groupId = "stage-group")
    public void onInteraction(String message) {
        EventEnvelope<InteractionOutPayload> envelope =
                codec.readEnvelope(message, INTERACTION_ENVELOPE_TYPE);
        InteractionOutPayload payload = envelope.payload();
        StageAdvice advice =
                stageEngine.evaluate(payload.toLiveStatus(), payload.toInteractionResult());

        AdviceOutPayload outPayload = AdviceOutPayload.of(toLiveAdvice(advice));
        EventEnvelope<AdviceOutPayload> outEnvelope =
                new EventEnvelope<>(envelope.eventId(), outPayload);
        kafkaTemplate.send(
                KafkaTopics.LIVE_ADVICE_OUT,
                envelope.eventId().roomId(),
                codec.writeValue(outEnvelope));
    }

    private LiveAdvice toLiveAdvice(StageAdvice advice) {
        return switch (advice) {
            case KeepCurrentStage(LiveStage currentStage, String guidance, StageScore score) ->
                    new LiveAdvice(
                            AdviceSource.STAGE_ENGINE,
                            toPriority(score.value()),
                            new PriorityScore(score.value()),
                            "STAGE_KEEP:" + currentStage.name(),
                            guidance,
                            "保持当前阶段：" + currentStage.name());
            case SwitchToNextStage(
                            LiveStage currentStage,
                            LiveStage nextStage,
                            String reason,
                            StageScore score) ->
                    new LiveAdvice(
                            AdviceSource.STAGE_ENGINE,
                            toPriority(score.value()),
                            new PriorityScore(score.value()),
                            "STAGE_SWITCH:" + nextStage.name(),
                            "从" + currentStage.name() + "切换至" + nextStage.name(),
                            reason);
        };
    }

    private static Priority toPriority(int score) {
        if (score >= 80) {
            return Priority.HIGH;
        }
        if (score >= 50) {
            return Priority.MEDIUM;
        }
        return Priority.LOW;
    }
}
