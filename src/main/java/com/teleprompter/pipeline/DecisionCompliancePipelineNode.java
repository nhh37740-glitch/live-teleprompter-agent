package com.teleprompter.pipeline;

import com.fasterxml.jackson.core.type.TypeReference;
import com.teleprompter.compliance.BannedWordProvider;
import com.teleprompter.compliance.ComplianceGuard;
import com.teleprompter.compliance.ComplianceResult;
import com.teleprompter.compliance.PassedCompliance;
import com.teleprompter.compliance.ReplacedCompliance;
import com.teleprompter.decision.AdviceSource;
import com.teleprompter.decision.DecisionHub;
import com.teleprompter.decision.DecisionResult;
import com.teleprompter.decision.LiveAdvice;
import com.teleprompter.decision.NoActionNeeded;
import com.teleprompter.decision.Priority;
import com.teleprompter.decision.PriorityScore;
import com.teleprompter.decision.SelectedAdvice;
import com.teleprompter.persistence.PromptHistoryRecord;
import com.teleprompter.persistence.PromptHistoryRepository;
import com.teleprompter.promptgen.DraftPrompt;
import com.teleprompter.promptgen.OpenRouterPromptGenerator;
import com.teleprompter.promptgen.PromptGenerator;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@EnableConfigurationProperties(TeleprompterFeatureProperties.class)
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
    private final BannedWordProvider bannedWordProvider;
    private final PromptHistoryRepository promptHistoryRepository;
    private final KafkaEventPublisher publisher;
    private final EnvelopeJsonCodec codec;
    private final PipelineMetrics metrics;
    private final TeleprompterFeatureProperties featureProperties;

    public DecisionCompliancePipelineNode(
            StringRedisTemplate redisTemplate,
            DecisionHub decisionHub,
            PromptGenerator promptGenerator,
            ComplianceGuard complianceGuard,
            ObjectProvider<BannedWordProvider> bannedWordProvider,
            PromptHistoryRepository promptHistoryRepository,
            KafkaEventPublisher publisher,
            EnvelopeJsonCodec codec,
            PipelineMetrics metrics,
            TeleprompterFeatureProperties featureProperties) {
        this.redisTemplate =
                Objects.requireNonNull(redisTemplate, "redisTemplate must not be null");
        this.decisionHub = Objects.requireNonNull(decisionHub, "decisionHub must not be null");
        this.promptGenerator =
                Objects.requireNonNull(promptGenerator, "promptGenerator must not be null");
        this.complianceGuard =
                Objects.requireNonNull(complianceGuard, "complianceGuard must not be null");
        this.bannedWordProvider =
                bannedWordProvider == null ? null : bannedWordProvider.getIfAvailable();
        this.promptHistoryRepository =
                Objects.requireNonNull(
                        promptHistoryRepository, "promptHistoryRepository must not be null");
        this.publisher = Objects.requireNonNull(publisher, "publisher must not be null");
        this.codec = Objects.requireNonNull(codec, "codec must not be null");
        this.metrics = Objects.requireNonNull(metrics, "metrics must not be null");
        this.featureProperties =
                Objects.requireNonNull(featureProperties, "featureProperties must not be null");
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

        long decisionStartNanos = System.nanoTime();
        long decisionElapsedNanos;
        Map<AdviceSource, AdviceOutPayload> joinedPayloads;
        List<AdviceOutPayload.AdviceCandidate> uncooledSellingCandidates;
        DecisionResult decision;
        try {
            joinedPayloads = extractJoinedPayloads(joined);
            uncooledSellingCandidates =
                    filterUncooledCandidates(
                            eventId.roomId(), joinedPayloads.get(AdviceSource.SELLING_POINT));
            List<LiveAdvice> proposals =
                    buildDecisionProposals(joinedPayloads, uncooledSellingCandidates);
            decision = decisionHub.decide(proposals);
        } finally {
            decisionElapsedNanos = System.nanoTime() - decisionStartNanos;
            metrics.recordNodeLatency(PipelineMetrics.NODE_DECISION, decisionElapsedNanos);
        }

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

        List<String> acquiredCooldownKeys = new ArrayList<>();
        List<AdviceOutPayload.AdviceCandidate> activeSellingCandidates = uncooledSellingCandidates;
        Long previousSeq = null;
        boolean updatedSeq = false;
        try {
            if (selected.winner().source() == AdviceSource.SELLING_POINT) {
                List<AdviceOutPayload.AdviceCandidate> acquiredCandidates = new ArrayList<>();
                for (AdviceOutPayload.AdviceCandidate candidate : uncooledSellingCandidates) {
                    String key = RedisKeys.cooldown(eventId.roomId(), candidate.cooldownKey());
                    Boolean acquired =
                            redisTemplate.opsForValue().setIfAbsent(key, "1", COOLDOWN_TTL);
                    if (Boolean.TRUE.equals(acquired)) {
                        acquiredCooldownKeys.add(key);
                        acquiredCandidates.add(candidate);
                    }
                }
                if (acquiredCandidates.isEmpty()) {
                    redisTemplate.delete(joinKey);
                    log.debug(
                            "All selling-point candidates active in cooldown for roomId={}, eventId={}",
                            eventId.roomId(),
                            eventId.eventId());
                    return;
                }
                activeSellingCandidates = acquiredCandidates;
                if (acquiredCandidates.size() < uncooledSellingCandidates.size()) {
                    LiveAdvice refreshedWinner = mergeSellingPointCandidates(acquiredCandidates);
                    selected =
                            new SelectedAdvice(
                                    refreshedWinner,
                                    selected.dropped(),
                                    selected.arbitrationReason());
                }
            } else {
                AdviceOutPayload winnerPayload = joinedPayloads.get(selected.winner().source());
                if (winnerPayload == null || winnerPayload.cooldownKey() == null) {
                    throw new IllegalStateException(
                            "Missing deterministic cooldownKey for winner source: "
                                    + selected.winner().source());
                }
                String key = RedisKeys.cooldown(eventId.roomId(), winnerPayload.cooldownKey());
                Boolean acquired = redisTemplate.opsForValue().setIfAbsent(key, "1", COOLDOWN_TTL);
                if (!Boolean.TRUE.equals(acquired)) {
                    redisTemplate.delete(joinKey);
                    log.debug(
                            "Cooldown active for roomId={}, cooldownKey={}",
                            eventId.roomId(),
                            winnerPayload.cooldownKey());
                    return;
                }
                acquiredCooldownKeys.add(key);
            }

            previousSeq = readLatestSeq(eventId.roomId());
            long llmStartNanos = System.nanoTime();
            long llmElapsedNanos;
            boolean llmFallback = false;
            DraftPrompt draft;
            try {
                if (!featureProperties.isLlmEnabled()) {
                    llmFallback = true;
                    metrics.incrementLlmFallback();
                    draft = OpenRouterPromptGenerator.buildFallbackDraft(selected);
                    log.info(
                            "LLM feature disabled; using local fallback for roomId={}, eventId={}, seq={}",
                            eventId.roomId(),
                            eventId.eventId(),
                            eventId.seq());
                } else {
                    try {
                        draft = promptGenerator.generate(selected);
                    } catch (RuntimeException ex) {
                        llmFallback = true;
                        metrics.incrementLlmFallback();
                        draft = OpenRouterPromptGenerator.buildFallbackDraft(selected);
                        log.warn(
                                "LLM generation failed; degraded to local fallback for roomId={}, eventId={}, seq={}: {}",
                                eventId.roomId(),
                                eventId.eventId(),
                                eventId.seq(),
                                ex.getMessage());
                    }
                }
            } finally {
                llmElapsedNanos = System.nanoTime() - llmStartNanos;
                metrics.recordNodeLatency(PipelineMetrics.NODE_LLM, llmElapsedNanos);
            }

            long complianceStartNanos = System.nanoTime();
            long complianceElapsedNanos;
            ComplianceResult compliance;
            try {
                compliance = complianceGuard.check(draft.suggestedScript());
            } finally {
                complianceElapsedNanos = System.nanoTime() - complianceStartNanos;
                metrics.recordNodeLatency(PipelineMetrics.NODE_COMPLIANCE, complianceElapsedNanos);
            }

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
                    metrics.incrementComplianceReplaced();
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

            Map<String, String> complianceReplacements =
                    resolveComplianceReplacements(hitBannedWords);
            List<String> matchedSellingPoints = extractSellingPointLabels(activeSellingCandidates);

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
                            Instant.now(),
                            draft.suggestedScript(),
                            complianceReplacements,
                            matchedSellingPoints,
                            selected.winner().source().name());
            EventEnvelope<PromptOutPayload> outEnvelope = envelope.withPayload(outPayload);
            publisher.publish(KafkaTopics.LIVE_PROMPT_OUT, outEnvelope);
            redisTemplate.delete(joinKey);

            long totalLatencyMs =
                    Math.max(0L, System.currentTimeMillis() - envelope.ingestedAtEpochMs());
            log.info(
                    "prompt_completed roomId={} eventId={} seq={} totalMs={} decisionMs={} llmMs={} complianceMs={} llmFallback={} complianceStatus={}",
                    eventId.roomId(),
                    eventId.eventId(),
                    eventId.seq(),
                    totalLatencyMs,
                    TimeUnit.NANOSECONDS.toMillis(decisionElapsedNanos),
                    TimeUnit.NANOSECONDS.toMillis(llmElapsedNanos),
                    TimeUnit.NANOSECONDS.toMillis(complianceElapsedNanos),
                    llmFallback,
                    complianceStatus);
        } catch (RuntimeException ex) {
            for (String key : acquiredCooldownKeys) {
                redisTemplate.delete(key);
            }
            if (updatedSeq) {
                restoreLatestSeq(eventId.roomId(), previousSeq);
            }
            throw ex;
        }
    }

    private List<AdviceOutPayload.AdviceCandidate> filterUncooledCandidates(
            String roomId, AdviceOutPayload sellingPayload) {
        if (sellingPayload == null || !sellingPayload.hasAdvice()) {
            return List.of();
        }
        List<AdviceOutPayload.AdviceCandidate> uncooled = new ArrayList<>();
        for (AdviceOutPayload.AdviceCandidate candidate : sellingPayload.effectiveCandidates()) {
            String key = RedisKeys.cooldown(roomId, candidate.cooldownKey());
            Boolean active = redisTemplate.hasKey(key);
            if (!Boolean.TRUE.equals(active)) {
                uncooled.add(candidate);
            } else {
                log.debug(
                        "Filtering cooled-down selling-point candidate roomId={}, cooldownKey={}",
                        roomId,
                        candidate.cooldownKey());
            }
        }
        return uncooled;
    }

    private List<LiveAdvice> buildDecisionProposals(
            Map<AdviceSource, AdviceOutPayload> joinedPayloads,
            List<AdviceOutPayload.AdviceCandidate> uncooledSellingCandidates) {
        List<LiveAdvice> proposals = new ArrayList<>(2);
        if (!uncooledSellingCandidates.isEmpty()) {
            proposals.add(mergeSellingPointCandidates(uncooledSellingCandidates));
        }
        AdviceOutPayload stageOut = joinedPayloads.get(AdviceSource.STAGE_ENGINE);
        if (stageOut != null && stageOut.hasAdvice() && stageOut.advice() != null) {
            proposals.add(stageOut.advice());
        }
        return proposals;
    }

    static LiveAdvice mergeSellingPointCandidates(
            List<AdviceOutPayload.AdviceCandidate> candidates) {
        if (candidates.size() == 1) {
            return candidates.getFirst().advice();
        }
        LiveAdvice primary = candidates.getFirst().advice();
        int maxScore = primary.score().value();
        Priority highestPriority = primary.priority();
        List<String> topics = new ArrayList<>(candidates.size());
        List<String> triggers = new ArrayList<>(candidates.size());
        List<String> materialSegments = new ArrayList<>(candidates.size());
        for (AdviceOutPayload.AdviceCandidate candidate : candidates) {
            LiveAdvice item = candidate.advice();
            if (item.score().value() > maxScore) {
                maxScore = item.score().value();
            }
            if (priorityRank(item.priority()) > priorityRank(highestPriority)) {
                highestPriority = item.priority();
            }
            topics.add(item.topic());
            triggers.add(item.triggerReason());
            materialSegments.add(item.topic() + "（" + item.material() + "）");
        }
        String mergedTopic = truncate(String.join(" / ", topics), 160);
        String mergedTrigger = truncate(String.join("；", triggers), 200);
        String mergedMaterial = String.join("；", materialSegments);
        return new LiveAdvice(
                AdviceSource.SELLING_POINT,
                highestPriority,
                new PriorityScore(maxScore),
                mergedTopic,
                mergedMaterial,
                mergedTrigger);
    }

    private Map<String, String> resolveComplianceReplacements(List<String> hitBannedWords) {
        if (hitBannedWords == null || hitBannedWords.isEmpty() || bannedWordProvider == null) {
            return Map.of();
        }
        Map<String, String> dictionary = bannedWordProvider.getBannedWords();
        if (dictionary == null || dictionary.isEmpty()) {
            return Map.of();
        }
        Map<String, String> replacements = new LinkedHashMap<>();
        for (String hit : hitBannedWords) {
            String replacement = dictionary.get(hit);
            if (replacement == null) {
                for (Map.Entry<String, String> entry : dictionary.entrySet()) {
                    if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(hit)) {
                        replacement = entry.getValue();
                        break;
                    }
                }
            }
            if (replacement != null) {
                replacements.put(hit, replacement);
            }
        }
        return replacements;
    }

    private static List<String> extractSellingPointLabels(
            List<AdviceOutPayload.AdviceCandidate> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        List<String> labels = new ArrayList<>(candidates.size());
        for (AdviceOutPayload.AdviceCandidate candidate : candidates) {
            String key = candidate.cooldownKey();
            String label = null;
            int firstColon = key.indexOf(':');
            if (firstColon >= 0) {
                int secondColon = key.indexOf(':', firstColon + 1);
                if (secondColon >= 0 && secondColon + 1 < key.length()) {
                    label = key.substring(secondColon + 1).trim();
                }
            }
            if (label == null || label.isBlank()) {
                label = candidate.advice().topic();
            }
            if (!labels.contains(label)) {
                labels.add(label);
            }
        }
        return labels;
    }

    private static int priorityRank(Priority priority) {
        return switch (priority) {
            case HIGH -> 3;
            case MEDIUM -> 2;
            case LOW -> 1;
        };
    }

    private static String truncate(String text, int maxLength) {
        if (text.length() <= maxLength) {
            return text;
        }
        return text.substring(0, maxLength);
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
