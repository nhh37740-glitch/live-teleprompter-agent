package com.teleprompter.sellingpoint;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.teleprompter.interaction.HotQuestion;
import com.teleprompter.interaction.InteractionResult;
import com.teleprompter.interaction.QuestionSignal;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class RuleBasedSellingPointMatcherTest {

    private static final Product HEADPHONE =
            new Product(
                    new SkuId("20001"),
                    "主动降噪蓝牙耳机",
                    "入耳式/45dB降噪",
                    new Price(new BigDecimal("299.00")),
                    List.of("主动降噪芯片", "钛合金振膜", "蓝牙5.4"),
                    List.of("深度降噪", "通透人声", "36小时续航"),
                    List.of(
                            "蓝牙5.4芯片，苹果iOS和安卓Android手机平板全兼容，开盖即连稳定不断连",
                            "单耳续航9小时，搭配充电仓总续航36小时，Type-C快充10分钟听歌2小时"));

    @Test
    void fastPathRuleMatchShouldSkipEmbeddingCalls() {
        AtomicInteger embedCalls = new AtomicInteger();
        TextEmbeddingClient stubClient =
                new TextEmbeddingClient() {
                    @Override
                    public boolean isReady() {
                        return true;
                    }

                    @Override
                    public List<double[]> embed(List<String> texts) {
                        embedCalls.incrementAndGet();
                        return texts.stream().map(t -> new double[] {1.0, 0.0}).toList();
                    }
                };
        SellingPointEmbeddingProperties embProps = new SellingPointEmbeddingProperties();
        embProps.setEnabled(true);
        EmbeddingSemanticMatcher semanticMatcher =
                new EmbeddingSemanticMatcher(stubClient, embProps);
        RuleBasedSellingPointMatcher matcher =
                new RuleBasedSellingPointMatcher(new SellingPointProperties(), semanticMatcher);

        InteractionResult interaction =
                new InteractionResult(
                        new QuestionSignal.Normal(List.of(new HotQuestion("地铁上降噪效果怎么样？", 2))),
                        List.of(),
                        false);

        SellingPointMatch match = matcher.match(HEADPHONE, interaction);
        MatchedSellingPoint matched = assertInstanceOf(MatchedSellingPoint.class, match);
        assertEquals("深度降噪", matched.point().benefit());
        assertTrue(matched.point().feature().contains("详细卖点："));
        assertTrue(matched.point().feature().contains("蓝牙5.4芯片"));
        assertEquals(0, embedCalls.get());
    }

    @Test
    void semanticFallbackShouldMatchUnseenQuestionAgainstHighlights() {
        Map<String, double[]> vectors =
                Map.of(
                        "苹果安卓都通用吗？",
                        new double[] {0.95, 0.31},
                        "蓝牙5.4芯片，苹果iOS和安卓Android手机平板全兼容，开盖即连稳定不断连",
                        new double[] {0.98, 0.20},
                        "单耳续航9小时，搭配充电仓总续航36小时，Type-C快充10分钟听歌2小时",
                        new double[] {0.10, 0.99});
        TextEmbeddingClient stubClient =
                new TextEmbeddingClient() {
                    @Override
                    public boolean isReady() {
                        return true;
                    }

                    @Override
                    public List<double[]> embed(List<String> texts) {
                        return texts.stream()
                                .map(t -> vectors.getOrDefault(t, new double[] {0.0, 1.0}))
                                .toList();
                    }
                };
        SellingPointEmbeddingProperties embProps = new SellingPointEmbeddingProperties();
        embProps.setEnabled(true);
        embProps.setSimilarityThreshold(0.60);
        EmbeddingSemanticMatcher semanticMatcher =
                new EmbeddingSemanticMatcher(stubClient, embProps);
        RuleBasedSellingPointMatcher matcher =
                new RuleBasedSellingPointMatcher(new SellingPointProperties(), semanticMatcher);

        InteractionResult interaction =
                new InteractionResult(
                        new QuestionSignal.Normal(List.of(new HotQuestion("苹果安卓都通用吗？", 2))),
                        List.of("耳机299价格太贵了"),
                        false);

        SellingPointMatch match = matcher.match(HEADPHONE, interaction);
        MatchedSellingPoint matched = assertInstanceOf(MatchedSellingPoint.class, match);
        assertEquals("蓝牙5.4芯片", matched.point().benefit());
        assertTrue(matched.point().feature().contains("苹果iOS和安卓Android"));
        assertTrue(matched.point().triggerReason().contains("语义匹配商品卖点"));
    }

    @Test
    void semanticFallbackShouldRejectChitchatBelowThreshold() {
        TextEmbeddingClient stubClient =
                new TextEmbeddingClient() {
                    @Override
                    public boolean isReady() {
                        return true;
                    }

                    @Override
                    public List<double[]> embed(List<String> texts) {
                        return texts.stream()
                                .map(
                                        t ->
                                                t.contains("衣服")
                                                        ? new double[] {0.0, 1.0}
                                                        : new double[] {1.0, 0.0})
                                .toList();
                    }
                };
        SellingPointEmbeddingProperties embProps = new SellingPointEmbeddingProperties();
        embProps.setEnabled(true);
        embProps.setSimilarityThreshold(0.60);
        EmbeddingSemanticMatcher semanticMatcher =
                new EmbeddingSemanticMatcher(stubClient, embProps);
        RuleBasedSellingPointMatcher matcher =
                new RuleBasedSellingPointMatcher(new SellingPointProperties(), semanticMatcher);

        InteractionResult interaction =
                new InteractionResult(
                        new QuestionSignal.Normal(List.of(new HotQuestion("主播今天衣服真好看吗？", 1))),
                        List.of(),
                        false);

        SellingPointMatch match = matcher.match(HEADPHONE, interaction);
        assertInstanceOf(NoSellingPointMatch.class, match);
    }

    @Test
    void semanticFallbackFailureShouldGracefullyDegradeToPriceObjection() {
        TextEmbeddingClient failingClient =
                new TextEmbeddingClient() {
                    @Override
                    public boolean isReady() {
                        return true;
                    }

                    @Override
                    public List<double[]> embed(List<String> texts) {
                        throw new IllegalStateException("Simulated embedding timeout");
                    }
                };
        SellingPointEmbeddingProperties embProps = new SellingPointEmbeddingProperties();
        embProps.setEnabled(true);
        EmbeddingSemanticMatcher semanticMatcher =
                new EmbeddingSemanticMatcher(failingClient, embProps);
        RuleBasedSellingPointMatcher matcher =
                new RuleBasedSellingPointMatcher(new SellingPointProperties(), semanticMatcher);

        InteractionResult interaction =
                new InteractionResult(
                        new QuestionSignal.Normal(List.of(new HotQuestion("苹果安卓都通用吗？", 2))),
                        List.of("耳机299价格太贵了"),
                        false);

        SellingPointMatch match = matcher.match(HEADPHONE, interaction);
        MatchedSellingPoint matched = assertInstanceOf(MatchedSellingPoint.class, match);
        assertEquals("高性价比", matched.point().benefit());
    }

    @Test
    void semanticFallbackShouldBatchMultipleCandidateQuestionsIntoSingleCall() {
        AtomicInteger embedCalls = new AtomicInteger();
        TextEmbeddingClient stubClient =
                new TextEmbeddingClient() {
                    @Override
                    public boolean isReady() {
                        return true;
                    }

                    @Override
                    public List<double[]> embed(List<String> texts) {
                        embedCalls.incrementAndGet();
                        return texts.stream()
                                .map(
                                        t -> {
                                            if (t.contains("充") || t.contains("续航")) {
                                                return new double[] {1.0, 0.0, 0.0};
                                            }
                                            if (t.contains("蓝牙")) {
                                                return new double[] {0.0, 1.0, 0.0};
                                            }
                                            return new double[] {0.0, 0.0, 1.0};
                                        })
                                .toList();
                    }
                };
        SellingPointEmbeddingProperties embProps = new SellingPointEmbeddingProperties();
        embProps.setEnabled(true);
        embProps.setSimilarityThreshold(0.60);
        EmbeddingSemanticMatcher semanticMatcher =
                new EmbeddingSemanticMatcher(stubClient, embProps);
        RuleBasedSellingPointMatcher matcher =
                new RuleBasedSellingPointMatcher(new SellingPointProperties(), semanticMatcher);

        InteractionResult interaction =
                new InteractionResult(
                        new QuestionSignal.Normal(
                                List.of(
                                        new HotQuestion("主播吃晚饭了吗？", 2),
                                        new HotQuestion("充一次电能用多久？", 2),
                                        new HotQuestion("发什么快递呀？", 1))),
                        List.of(),
                        false);

        SellingPointMatch match = matcher.match(HEADPHONE, interaction);
        MatchedSellingPoint matched = assertInstanceOf(MatchedSellingPoint.class, match);
        assertEquals("单耳续航9小时", matched.point().benefit());
        assertEquals(1, embedCalls.get());
    }

    @Test
    void matchTopShouldGroupMultipleQuestionsUnderSameBenefitAndReturnTopThree() {
        AtomicInteger embedCalls = new AtomicInteger();
        TextEmbeddingClient stubClient =
                new TextEmbeddingClient() {
                    @Override
                    public boolean isReady() {
                        return true;
                    }

                    @Override
                    public List<double[]> embed(List<String> texts) {
                        embedCalls.incrementAndGet();
                        return texts.stream()
                                .map(
                                        t -> {
                                            if (t.contains("苹果")
                                                    || t.contains("安卓")
                                                    || t.contains("蓝牙")) {
                                                return new double[] {1.0, 0.0, 0.0};
                                            }
                                            if (t.contains("充") || t.contains("续航")) {
                                                return new double[] {0.0, 1.0, 0.0};
                                            }
                                            return new double[] {0.0, 0.0, 1.0};
                                        })
                                .toList();
                    }
                };
        SellingPointEmbeddingProperties embProps = new SellingPointEmbeddingProperties();
        embProps.setEnabled(true);
        embProps.setSimilarityThreshold(0.60);
        EmbeddingSemanticMatcher semanticMatcher =
                new EmbeddingSemanticMatcher(stubClient, embProps);
        RuleBasedSellingPointMatcher matcher =
                new RuleBasedSellingPointMatcher(new SellingPointProperties(), semanticMatcher);

        InteractionResult interaction =
                new InteractionResult(
                        new QuestionSignal.Normal(
                                List.of(
                                        new HotQuestion("降噪效果怎么样？", 1),
                                        new HotQuestion("坐地铁戴着降噪明显吗？", 1),
                                        new HotQuestion("苹果安卓都通用吗？", 1),
                                        new HotQuestion("充一次电能听多久？", 1),
                                        new HotQuestion("主播今天衣服真好看吗？", 1))),
                        List.of(),
                        false);

        List<SellingPoint> topPoints = matcher.matchTop(HEADPHONE, interaction, 3);
        assertEquals(3, topPoints.size());
        assertEquals(1, embedCalls.get());

        SellingPoint noisePoint = topPoints.getFirst();
        assertEquals("深度降噪", noisePoint.benefit());
        assertTrue(noisePoint.triggerReason().contains("降噪效果怎么样？"));
        assertTrue(noisePoint.triggerReason().contains("坐地铁戴着降噪明显吗？"));

        List<String> benefits = topPoints.stream().map(SellingPoint::benefit).toList();
        assertTrue(benefits.contains("蓝牙5.4芯片"));
        assertTrue(benefits.contains("单耳续航9小时"));
    }
}
