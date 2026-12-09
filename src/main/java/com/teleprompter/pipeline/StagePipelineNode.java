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
import org.springframework.stereotype.Component;

@Component
public class StagePipelineNode {

    private static final TypeReference<EventEnvelope<InteractionOutPayload>>
            INTERACTION_ENVELOPE_TYPE = new TypeReference<>() {};

    private final StageEngine stageEngine;
    private final KafkaEventPublisher publisher;
    private final EnvelopeJsonCodec codec;
    private final PipelineMetrics metrics;

    public StagePipelineNode(
            StageEngine stageEngine,
            KafkaEventPublisher publisher,
            EnvelopeJsonCodec codec,
            PipelineMetrics metrics) {
        this.stageEngine = Objects.requireNonNull(stageEngine, "stageEngine must not be null");
        this.publisher = Objects.requireNonNull(publisher, "publisher must not be null");
        this.codec = Objects.requireNonNull(codec, "codec must not be null");
        this.metrics = Objects.requireNonNull(metrics, "metrics must not be null");
    }

    @KafkaListener(topics = KafkaTopics.LIVE_INTERACTION_OUT, groupId = "stage-group")
    public void onInteraction(String message) {
        long startNanos = System.nanoTime();
        try {
            EventEnvelope<InteractionOutPayload> envelope =
                    codec.readEnvelope(message, INTERACTION_ENVELOPE_TYPE);
            InteractionOutPayload payload = envelope.payload();
            StageAdvice advice =
                    stageEngine.evaluate(payload.toLiveStatus(), payload.toInteractionResult());

            AdviceOutPayload outPayload = toAdviceOut(advice);
            EventEnvelope<AdviceOutPayload> outEnvelope = envelope.withPayload(outPayload);
            publisher.publish(KafkaTopics.LIVE_ADVICE_OUT, outEnvelope);
        } finally {
            metrics.recordNodeLatency(PipelineMetrics.NODE_STAGE, System.nanoTime() - startNanos);
        }
    }

    private AdviceOutPayload toAdviceOut(StageAdvice advice) {
        return switch (advice) {
            case KeepCurrentStage(LiveStage currentStage, String guidance, StageScore score) -> {
                String cooldownKey = "STAGE_ENGINE:" + currentStage.name();
                LiveAdvice liveAdvice =
                        new LiveAdvice(
                                AdviceSource.STAGE_ENGINE,
                                toPriority(score.value()),
                                new PriorityScore(score.value()),
                                "STAGE_KEEP:" + currentStage.name(),
                                guidance,
                                "保持当前阶段：" + currentStage.name());
                yield AdviceOutPayload.of(liveAdvice, cooldownKey);
            }
            case SwitchToNextStage(
                            LiveStage currentStage,
                            LiveStage nextStage,
                            String reason,
                            StageScore score) -> {
                String cooldownKey = "STAGE_ENGINE:" + nextStage.name();
                LiveAdvice liveAdvice =
                        new LiveAdvice(
                                AdviceSource.STAGE_ENGINE,
                                toPriority(score.value()),
                                new PriorityScore(score.value()),
                                "STAGE_SWITCH:" + nextStage.name(),
                                "从" + currentStage.name() + "切换至" + nextStage.name(),
                                reason);
                yield AdviceOutPayload.of(liveAdvice, cooldownKey);
            }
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
