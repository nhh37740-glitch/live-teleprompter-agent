package com.teleprompter.pipeline;

import com.fasterxml.jackson.core.type.TypeReference;
import com.teleprompter.compliance.ComplianceGuard;
import com.teleprompter.compliance.ComplianceResult;
import com.teleprompter.compliance.PassedCompliance;
import com.teleprompter.compliance.ReplacedCompliance;
import com.teleprompter.decision.AdviceSource;
import com.teleprompter.decision.DecisionHub;
import com.teleprompter.decision.DecisionResult;
import com.teleprompter.decision.LiveAdvice;
import com.teleprompter.decision.NoActionNeeded;
import com.teleprompter.decision.SelectedAdvice;
import com.teleprompter.persistence.PromptHistoryRecord;
import com.teleprompter.persistence.PromptHistoryRepository;
import com.teleprompter.promptgen.DraftPrompt;
import com.teleprompter.promptgen.PromptGenerator;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class DecisionCompliancePipelineNode {

    private static final Logger log = LoggerFactory.getLogger(DecisionCompliancePipelineNode.class);
    private static final TypeReference<EventEnvelope<AdviceOutPayload>> ADVICE_ENVELOPE_TYPE =
            new TypeReference<>() {};
    private static final Duration JOIN_TTL = Duration.ofSeconds(3);
    private static final Duration COOLDOWN_TTL = Duration.ofSeconds(30);

    private final StringRedisTemplate redisTemplate;
    private final DecisionHub decisionHub;
    private final PromptGenerator promptGenerator;
    private final ComplianceGuard complianceGuard;
    private final PromptHistoryRepository promptHistoryRepository;
    private final KafkaEventPublisher publisher;
    private final EnvelopeJsonCodec codec;

    public DecisionCompliancePipelineNode(
            StringRedisTemplate redisTemplate,
            DecisionHub decisionHub,
            PromptGenerator promptGenerator,
            ComplianceGuard complianceGuard,
            PromptHistoryRepository promptHistoryRepository,
            KafkaEventPublisher publisher,
            EnvelopeJsonCodec codec) {
        this.redisTemplate =
                Objects.requireNonNull(redisTemplate, "redisTemplate must not be null");
        this.decisionHub = Objects.requireNonNull(decisionHub, "decisionHub must not be null");
        this.promptGenerator =
                Objects.requireNonNull(promptGenerator, "promptGenerator must not be null");
        this.complianceGuard =
                Objects.requireNonNull(complianceGuard, "complianceGuard must not be null");
        this.promptHistoryRepository =
                Objects.requireNonNull(
                        promptHistoryRepository, "promptHistoryRepository must not be null");
        this.publisher = Objects.requireNonNull(publisher, "publisher must not be null");
        this.codec = Objects.requireNonNull(codec, "codec must not be null");
    }

    @KafkaListener(topics = KafkaTopics.LIVE_ADVICE_OUT, groupId = "decision-group")
    public void onAdvice(String message) {
        EventEnvelope<AdviceOutPayload> envelope =
                codec.readEnvelope(message, ADVICE_ENVELOPE_TYPE);
        LiveEventId eventId = envelope.eventId();
        AdviceOutPayload incoming = envelope.payload();

        Long latestSeq = readLatestSeq(eventId.roomId());
        if (latestSeq != null && eventId.seq() < latestSeq) {
            log.debug(
                    "Discarding stale advice for roomId={}, eventId={}, seq={}, latestSeq={}",
                    eventId.roomId(),
                    eventId.eventId(),
                    eventId.seq(),
                    latestSeq);
            return;
        }

        String joinKey = RedisKeys.join(eventId.roomId(), eventId.eventId());
        redisTemplate
                .opsForHash()
                .put(joinKey, incoming.source().name(), codec.writeValue(incoming));
        redisTemplate.expire(joinKey, JOIN_TTL);

        Map<Object, Object> joined = redisTemplate.opsForHash().entries(joinKey);
        if (!joined.containsKey(AdviceSource.SELLING_POINT.name())
                || !joined.containsKey(AdviceSource.STAGE_ENGINE.name())) {
            return;
        }

        Map<AdviceSource, AdviceOutPayload> joinedPayloads = extractJoinedPayloads(joined);
        List<LiveAdvice> proposals = extractProposals(joinedPayloads);
        DecisionResult decision = decisionHub.decide(proposals);
        SelectedAdvice selected;
        switch (decision) {
            case NoActionNeeded(String reason) -> {
                redisTemplate.delete(joinKey);
                log.debug(
                        "No action needed for roomId={}, eventId={}: {}",
                        eventId.roomId(),
                        eventId.eventId(),
                        reason);
                return;
            }
            case SelectedAdvice chosen -> selected = chosen;
        }

        AdviceOutPayload winnerPayload = joinedPayloads.get(selected.winner().source());
        if (winnerPayload == null || winnerPayload.cooldownKey() == null) {
            throw new IllegalStateException(
                    "Missing deterministic cooldownKey for winner source: "
                            + selected.winner().source());
        }

        String cooldownKey = RedisKeys.cooldown(eventId.roomId(), winnerPayload.cooldownKey());
        Boolean acquired = redisTemplate.opsForValue().setIfAbsent(cooldownKey, "1", COOLDOWN_TTL);
        if (!Boolean.TRUE.equals(acquired)) {
            redisTemplate.delete(joinKey);
            log.debug(
                    "Cooldown active for roomId={}, cooldownKey={}",
                    eventId.roomId(),
                    winnerPayload.cooldownKey());
            return;
        }

        Long previousSeq = readLatestSeq(eventId.roomId());
        boolean updatedSeq = false;
        try {
            DraftPrompt draft = promptGenerator.generate(selected);
            ComplianceResult compliance = complianceGuard.check(draft.suggestedScript());
            String finalScript;
            String complianceStatus;
            List<String> hitBannedWords;
            switch (compliance) {
                case PassedCompliance(String cleanText) -> {
                    finalScript = cleanText;
                    complianceStatus = "PASSED";
                    hitBannedWords = List.of();
                }
                case ReplacedCompliance(String cleanText, List<String> words) -> {
                    finalScript = cleanText;
                    complianceStatus = "REPLACED";
                    hitBannedWords = words;
                }
            }

            updatedSeq = updateLatestSeq(eventId.roomId(), eventId.seq(), previousSeq);

            PromptHistoryRecord historyRecord =
                    new PromptHistoryRecord(
                            eventId.roomId(),
                            eventId.eventId(),
                            eventId.seq(),
                            draft.priority(),
                            finalScript,
                            draft.actionAdvice(),
                            draft.triggerReason(),
                            complianceStatus,
                            hitBannedWords);
            promptHistoryRepository.save(historyRecord);

            PromptOutPayload outPayload =
                    new PromptOutPayload(
                            eventId.roomId(),
                            eventId.eventId(),
                            eventId.seq(),
                            draft.priority(),
                            finalScript,
                            draft.actionAdvice(),
                            draft.triggerReason(),
                            complianceStatus,
                            hitBannedWords,
                            Instant.now());
            EventEnvelope<PromptOutPayload> outEnvelope = new EventEnvelope<>(eventId, outPayload);
            publisher.publish(KafkaTopics.LIVE_PROMPT_OUT, outEnvelope);
            redisTemplate.delete(joinKey);
        } catch (RuntimeException ex) {
            redisTemplate.delete(cooldownKey);
            if (updatedSeq) {
                restoreLatestSeq(eventId.roomId(), previousSeq);
            }
            throw ex;
        }
    }

    private Map<AdviceSource, AdviceOutPayload> extractJoinedPayloads(Map<Object, Object> joined) {
        Map<AdviceSource, AdviceOutPayload> payloads = new EnumMap<>(AdviceSource.class);
        for (AdviceSource source : List.of(AdviceSource.SELLING_POINT, AdviceSource.STAGE_ENGINE)) {
            Object raw = joined.get(source.name());
            if (raw instanceof String json) {
                payloads.put(source, codec.readValue(json, AdviceOutPayload.class));
            }
        }
        return payloads;
    }

    private List<LiveAdvice> extractProposals(Map<AdviceSource, AdviceOutPayload> joinedPayloads) {
        List<LiveAdvice> proposals = new ArrayList<>(2);
        for (AdviceSource source : List.of(AdviceSource.SELLING_POINT, AdviceSource.STAGE_ENGINE)) {
            AdviceOutPayload adviceOut = joinedPayloads.get(source);
            if (adviceOut != null && adviceOut.hasAdvice() && adviceOut.advice() != null) {
                proposals.add(adviceOut.advice());
            }
        }
        return proposals;
    }

    private Long readLatestSeq(String roomId) {
        String raw = redisTemplate.opsForValue().get(RedisKeys.latestSeq(roomId));
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException ex) {
            log.warn("Ignoring invalid latest_seq value '{}' for roomId={}", raw, roomId);
            return null;
        }
    }

    private boolean updateLatestSeq(String roomId, long seq, Long current) {
        if (current == null || seq > current) {
            redisTemplate.opsForValue().set(RedisKeys.latestSeq(roomId), String.valueOf(seq));
            return true;
        }
        return false;
    }

    private void restoreLatestSeq(String roomId, Long previousSeq) {
        String key = RedisKeys.latestSeq(roomId);
        if (previousSeq == null) {
            redisTemplate.delete(key);
        } else {
            redisTemplate.opsForValue().set(key, String.valueOf(previousSeq));
        }
    }
}
