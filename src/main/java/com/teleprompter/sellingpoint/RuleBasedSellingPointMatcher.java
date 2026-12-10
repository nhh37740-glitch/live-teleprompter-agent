package com.teleprompter.sellingpoint;

import com.teleprompter.interaction.HotQuestion;
import com.teleprompter.interaction.InteractionResult;
import com.teleprompter.interaction.QuestionSignal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;

@Service
@EnableConfigurationProperties(SellingPointProperties.class)
public class RuleBasedSellingPointMatcher implements SellingPointMatcher {

    private static final List<String> PRICE_KEYWORDS = List.of("贵", "不划算", "价格", "便宜", "优惠");

    private static final Map<String, List<String>> CONCERN_SYNONYMS =
            Map.ofEntries(
                    Map.entry("油皮", List.of("控油", "水杨酸", "烟酰胺", "修护")),
                    Map.entry("出油", List.of("控油", "水杨酸", "清爽")),
                    Map.entry("痘", List.of("控油", "水杨酸", "修护", "舒缓")),
                    Map.entry("干皮", List.of("保湿", "补水", "透明质酸", "角鲨烷", "修护")),
                    Map.entry("敏感", List.of("舒缓", "温和", "修护", "神经酰胺", "积雪草")),
                    Map.entry("抗老", List.of("紧致", "玻色因", "淡纹", "胜肽")),
                    Map.entry("降噪", List.of("降噪", "主动降噪", "通透", "芯片")),
                    Map.entry("地铁", List.of("降噪", "续航", "蓝牙")),
                    Map.entry("暖和", List.of("保暖", "白鸭绒", "锁温", "抗寒")),
                    Map.entry("零下", List.of("保暖", "白鸭绒", "锁温", "抗寒")),
                    Map.entry("充绒", List.of("白鸭绒", "保暖", "防钻绒")),
                    Map.entry("钻绒", List.of("防钻绒", "白鸭绒", "保暖")),
                    Map.entry("减脂", List.of("减脂", "低卡", "0蔗糖", "低脂")),
                    Map.entry("含糖", List.of("0蔗糖", "0糖", "低糖", "减脂")),
                    Map.entry("蔗糖", List.of("0蔗糖", "低卡", "减脂")),
                    Map.entry("风力", List.of("快干", "无刷马达", "11万转")),
                    Map.entry("吹干", List.of("快干", "无刷马达", "负离子")),
                    Map.entry("伤发", List.of("不伤发", "负离子", "恒温")),
                    Map.entry("伤头发", List.of("不伤发", "负离子", "恒温", "毛躁")));

    private final SellingPointProperties properties;
    private final EmbeddingSemanticMatcher semanticMatcher;

    public RuleBasedSellingPointMatcher(SellingPointProperties properties) {
        this(properties, (EmbeddingSemanticMatcher) null);
    }

    @Autowired
    public RuleBasedSellingPointMatcher(
            SellingPointProperties properties,
            ObjectProvider<EmbeddingSemanticMatcher> semanticMatcherProvider) {
        this(
                properties,
                semanticMatcherProvider == null ? null : semanticMatcherProvider.getIfAvailable());
    }

    RuleBasedSellingPointMatcher(
            SellingPointProperties properties, EmbeddingSemanticMatcher semanticMatcher) {
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.semanticMatcher = semanticMatcher;
    }

    @Override
    public SellingPointMatch match(Product product, InteractionResult interaction) {
        Objects.requireNonNull(product, "product must not be null");
        Objects.requireNonNull(interaction, "interaction must not be null");

        List<CandidateQuestion> candidates = extractCandidates(interaction.questionSignal());
        for (CandidateQuestion candidate : candidates) {
            String matchedBenefit = findMatchedBenefit(product, candidate.question().text());
            if (matchedBenefit != null) {
                int score =
                        candidate.spam()
                                ? properties.getSpamBaseScore()
                                : properties.getNormalQuestionScore();
                String feature =
                        buildFeatureWithHighlights(
                                product, candidate.question().text(), matchedBenefit);
                String topic = product.name() + "-" + matchedBenefit;
                String triggerReason =
                        truncate(
                                (candidate.spam() ? "弹幕高频刷屏提问：" : "弹幕关注商品卖点提问：")
                                        + candidate.question().text(),
                                200);
                return new MatchedSellingPoint(
                        new SellingPoint(
                                topic,
                                feature,
                                matchedBenefit,
                                triggerReason,
                                new MatchScore(score)));
            }
        }

        if (semanticMatcher != null && semanticMatcher.isEnabled() && !candidates.isEmpty()) {
            List<String> questionTexts = candidates.stream().map(c -> c.question().text()).toList();
            Optional<EmbeddingSemanticMatcher.BatchSemanticHit> batchHitOpt =
                    semanticMatcher.matchFirst(product, questionTexts);
            if (batchHitOpt.isPresent()) {
                EmbeddingSemanticMatcher.BatchSemanticHit batchHit = batchHitOpt.get();
                CandidateQuestion candidate = candidates.get(batchHit.candidateIndex());
                EmbeddingSemanticMatcher.SemanticHit hit = batchHit.hit();
                int score =
                        candidate.spam()
                                ? properties.getSpamBaseScore()
                                : properties.getNormalQuestionScore();
                String feature = hit.matchedPassage() + "；" + buildFeatureSummary(product);
                String topic = product.name() + "-" + hit.benefit();
                String triggerReason =
                        truncate(
                                String.format(
                                        Locale.ROOT,
                                        "语义匹配商品卖点(相似度%.2f)：%s",
                                        hit.similarity(),
                                        candidate.question().text()),
                                200);
                return new MatchedSellingPoint(
                        new SellingPoint(
                                topic,
                                feature,
                                hit.benefit(),
                                triggerReason,
                                new MatchScore(score)));
            }
        }

        for (String negative : interaction.negativeComments()) {
            if (containsAny(negative, PRICE_KEYWORDS)) {
                String feature =
                        product.name()
                                + "（"
                                + product.spec()
                                + "，"
                                + product.price().amount()
                                + "元，"
                                + buildFeatureWithHighlights(product, negative, "高性价比")
                                + "）";
                return new MatchedSellingPoint(
                        new SellingPoint(
                                product.name() + "-性价比回应",
                                feature,
                                "高性价比",
                                truncate("观众反馈价格偏高：" + negative, 200),
                                new MatchScore(properties.getNegativePriceScore())));
            }
        }

        return new NoSellingPointMatch("未命中当前商品卖点提问或价格异议");
    }

    private static List<CandidateQuestion> extractCandidates(QuestionSignal signal) {
        List<CandidateQuestion> candidates = new ArrayList<>();
        switch (signal) {
            case QuestionSignal.None() -> {}
            case QuestionSignal.Normal(List<HotQuestion> questions) -> {
                for (HotQuestion question : questions) {
                    candidates.add(new CandidateQuestion(question, false));
                }
            }
            case QuestionSignal.Spam(HotQuestion trigger, List<HotQuestion> others) -> {
                candidates.add(new CandidateQuestion(trigger, true));
                for (HotQuestion other : others) {
                    candidates.add(new CandidateQuestion(other, false));
                }
            }
        }
        return candidates;
    }

    private static String findMatchedBenefit(Product product, String questionText) {
        List<String> expandedTerms = new ArrayList<>();
        for (Map.Entry<String, List<String>> entry : CONCERN_SYNONYMS.entrySet()) {
            if (questionText.contains(entry.getKey())) {
                expandedTerms.addAll(entry.getValue());
            }
        }

        for (String benefit : product.benefits()) {
            if (matchesAttribute(questionText, expandedTerms, benefit)) {
                return benefit;
            }
        }
        for (String ingredient : product.ingredients()) {
            if (matchesAttribute(questionText, expandedTerms, ingredient)) {
                return product.benefits().getFirst();
            }
        }
        if (hasTwoCharOverlap(questionText, product.name())) {
            return product.benefits().getFirst();
        }
        return null;
    }

    private static boolean matchesAttribute(
            String questionText, List<String> expandedTerms, String attribute) {
        if (questionText.contains(attribute) || hasTwoCharOverlap(questionText, attribute)) {
            return true;
        }
        for (String term : expandedTerms) {
            if (attribute.contains(term) || term.contains(attribute)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasTwoCharOverlap(String questionText, String target) {
        if (target == null || target.length() < 2) {
            return false;
        }
        for (int i = 0; i <= target.length() - 2; i++) {
            String bigram = target.substring(i, i + 2);
            if (!bigram.isBlank() && questionText.contains(bigram)) {
                return true;
            }
        }
        return false;
    }

    private static String buildFeatureSummary(Product product) {
        if (product.ingredients().isEmpty()) {
            return product.name() + "（" + product.spec() + "）";
        }
        return "核心成分与配置：" + String.join("、", product.ingredients());
    }

    private static String buildFeatureWithHighlights(
            Product product, String questionText, String matchedBenefit) {
        String base = buildFeatureSummary(product);
        List<String> highlights = product.highlights();
        if (highlights.isEmpty()) {
            return base;
        }
        List<String> prioritized = new ArrayList<>();
        for (String highlight : highlights) {
            if (highlightMatchesContext(highlight, questionText, matchedBenefit)) {
                prioritized.add(highlight);
                if (prioritized.size() == 2) {
                    break;
                }
            }
        }
        for (String highlight : highlights) {
            if (prioritized.size() == 2) {
                break;
            }
            if (!prioritized.contains(highlight)) {
                prioritized.add(highlight);
            }
        }
        return base + "；详细卖点：" + String.join("；", prioritized);
    }

    private static boolean highlightMatchesContext(
            String highlight, String questionText, String matchedBenefit) {
        if (matchedBenefit != null
                && !matchedBenefit.isBlank()
                && highlight.contains(matchedBenefit)) {
            return true;
        }
        return questionText != null
                && !questionText.isBlank()
                && hasTwoCharOverlap(questionText, highlight);
    }

    private static boolean containsAny(String text, List<String> keywords) {
        for (String keyword : keywords) {
            if (text.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private static String truncate(String text, int maxLength) {
        if (text.length() <= maxLength) {
            return text;
        }
        return text.substring(0, maxLength);
    }

    private record CandidateQuestion(HotQuestion question, boolean spam) {}
}
