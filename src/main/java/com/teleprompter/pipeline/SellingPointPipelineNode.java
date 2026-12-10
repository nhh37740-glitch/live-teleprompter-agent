package com.teleprompter.pipeline;

import com.fasterxml.jackson.core.type.TypeReference;
import com.teleprompter.decision.AdviceSource;
import com.teleprompter.decision.LiveAdvice;
import com.teleprompter.decision.Priority;
import com.teleprompter.decision.PriorityScore;
import com.teleprompter.persistence.ProductRepository;
import com.teleprompter.sellingpoint.Product;
import com.teleprompter.sellingpoint.SellingPoint;
import com.teleprompter.sellingpoint.SellingPointMatcher;
import com.teleprompter.sellingpoint.SkuId;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class SellingPointPipelineNode {

    private static final TypeReference<EventEnvelope<InteractionOutPayload>>
            INTERACTION_ENVELOPE_TYPE = new TypeReference<>() {};
    private static final Duration PRODUCT_CACHE_TTL = Duration.ofMinutes(10);

    private static final int MAX_SELLING_POINT_CANDIDATES = 3;

    private final ProductRepository productRepository;
    private final SellingPointMatcher sellingPointMatcher;
    private final StringRedisTemplate redisTemplate;
    private final KafkaEventPublisher publisher;
    private final EnvelopeJsonCodec codec;
    private final PipelineMetrics metrics;

    public SellingPointPipelineNode(
            ProductRepository productRepository,
            SellingPointMatcher sellingPointMatcher,
            StringRedisTemplate redisTemplate,
            KafkaEventPublisher publisher,
            EnvelopeJsonCodec codec,
            PipelineMetrics metrics) {
        this.productRepository =
                Objects.requireNonNull(productRepository, "productRepository must not be null");
        this.sellingPointMatcher =
                Objects.requireNonNull(sellingPointMatcher, "sellingPointMatcher must not be null");
        this.redisTemplate =
                Objects.requireNonNull(redisTemplate, "redisTemplate must not be null");
        this.publisher = Objects.requireNonNull(publisher, "publisher must not be null");
        this.codec = Objects.requireNonNull(codec, "codec must not be null");
        this.metrics = Objects.requireNonNull(metrics, "metrics must not be null");
    }

    @KafkaListener(topics = KafkaTopics.LIVE_INTERACTION_OUT, groupId = "sellingpoint-group")
    public void onInteraction(String message) {
        long startNanos = System.nanoTime();
        try {
            EventEnvelope<InteractionOutPayload> envelope =
                    codec.readEnvelope(message, INTERACTION_ENVELOPE_TYPE);
            InteractionOutPayload payload = envelope.payload();
            Optional<Product> productOpt = loadProduct(payload.skuId());

            AdviceOutPayload outPayload;
            if (productOpt.isEmpty()) {
                outPayload =
                        AdviceOutPayload.noAdvice(
                                AdviceSource.SELLING_POINT,
                                "Product not found: " + payload.skuId());
            } else {
                Product product = productOpt.get();
                List<SellingPoint> topPoints =
                        sellingPointMatcher.matchTop(
                                product,
                                payload.toInteractionResult(),
                                MAX_SELLING_POINT_CANDIDATES);
                outPayload = toAdviceOut(product, topPoints);
            }

            EventEnvelope<AdviceOutPayload> outEnvelope = envelope.withPayload(outPayload);
            publisher.publish(KafkaTopics.LIVE_ADVICE_OUT, outEnvelope);
        } finally {
            metrics.recordNodeLatency(
                    PipelineMetrics.NODE_SELLING_POINT, System.nanoTime() - startNanos);
        }
    }

    private Optional<Product> loadProduct(String skuId) {
        String cacheKey = RedisKeys.product(skuId);
        String cachedJson = redisTemplate.opsForValue().get(cacheKey);
        if (cachedJson != null && !cachedJson.isBlank()) {
            return Optional.of(codec.readValue(cachedJson, CachedProductPayload.class).toDomain());
        }
        Optional<Product> loaded = productRepository.findBySkuId(new SkuId(skuId));
        loaded.ifPresent(
                product ->
                        redisTemplate
                                .opsForValue()
                                .set(
                                        cacheKey,
                                        codec.writeValue(CachedProductPayload.from(product)),
                                        PRODUCT_CACHE_TTL));
        return loaded;
    }

    private AdviceOutPayload toAdviceOut(Product product, List<SellingPoint> points) {
        if (points == null || points.isEmpty()) {
            return AdviceOutPayload.noAdvice(
                    AdviceSource.SELLING_POINT, "未命中当前商品卖点提问或价格异议");
        }
        List<AdviceOutPayload.AdviceCandidate> candidates =
                points.stream().map(point -> toCandidate(product, point)).toList();
        return AdviceOutPayload.ofCandidates(AdviceSource.SELLING_POINT, candidates);
    }

    private AdviceOutPayload.AdviceCandidate toCandidate(Product product, SellingPoint point) {
        String cooldownKey =
                "SELLING_POINT:" + product.skuId().value().trim() + ":" + point.benefit().trim();
        LiveAdvice advice =
                new LiveAdvice(
                        AdviceSource.SELLING_POINT,
                        toPriority(point.score().value()),
                        new PriorityScore(point.score().value()),
                        point.topic(),
                        point.feature() + "：" + point.benefit(),
                        point.triggerReason());
        return new AdviceOutPayload.AdviceCandidate(advice, cooldownKey);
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
