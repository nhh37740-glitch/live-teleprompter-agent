package com.teleprompter.sellingpoint;

import com.teleprompter.interaction.HotQuestion;
import com.teleprompter.interaction.InteractionResult;
import com.teleprompter.interaction.QuestionSignal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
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
        List<SellingPoint> top = matchTop(product, interaction, 1);
        if (top.isEmpty()) {
            return new NoSellingPointMatch("未命中当前商品卖点提问或价格异议");
        }
        return new MatchedSellingPoint(top.getFirst());
    }

    @Override
    public List<SellingPoint> matchTop(
            Product product, InteractionResult interaction, int maxResults) {
        Objects.requireNonNull(product, "product must not be null");
        Objects.requireNonNull(interaction, "interaction must not be null");
        int targetLimit = Math.max(1, Math.min(maxResults, properties.getMaxMatchedPoints()));

        List<CandidateQuestion> candidates =
                extractCandidates(
                        interaction.questionSignal(), properties.getMaxEvaluatedQuestions());
        Map<String, BenefitGroup> grouped = new LinkedHashMap<>();
        List<CandidateQuestion> unmatchedForSemantic = new ArrayList<>();

        for (CandidateQuestion candidate : candidates) {
            String matchedBenefit = findMatchedBenefit(product, candidate.question().text());
            if (matchedBenefit != null) {
                BenefitGroup group = grouped.computeIfAbsent(matchedBenefit, BenefitGroup::new);
                group.addRuleHit(candidate, properties.getMaxQuestionsPerPoint());
            } else {
                unmatchedForSemantic.add(candidate);
            }
        }

        if (!unmatchedForSemantic.isEmpty()
                && semanticMatcher != null
                && semanticMatcher.isEnabled()
                && (maxResults > 1 || grouped.isEmpty())) {
            List<String> questionTexts =
                    unmatchedForSemantic.stream().map(c -> c.question().text()).toList();
            Map<Integer, EmbeddingSemanticMatcher.SemanticHit> semanticHits =
                    semanticMatcher.matchAll(product, questionTexts);
            for (Map.Entry<Integer, EmbeddingSemanticMatcher.SemanticHit> entry :
                    semanticHits.entrySet()) {
                int idx = entry.getKey();
                if (idx < 0 || idx >= unmatchedForSemantic.size()) {
                    continue;
                }
                CandidateQuestion candidate = unmatchedForSemantic.get(idx);
                EmbeddingSemanticMatcher.SemanticHit hit = entry.getValue();
                BenefitGroup group = grouped.computeIfAbsent(hit.benefit(), BenefitGroup::new);
                group.addSemanticHit(candidate, hit, properties.getMaxQuestionsPerPoint());
            }
        }

        List<BenefitGroup> rankedGroups =
                grouped.values().stream()
                        .sorted(
                                Comparator.comparingInt(
                                                (BenefitGroup g) -> groupScore(g, properties))
                                        .reversed()
                                        .thenComparing(
                                                Comparator.comparingInt(
                                                                BenefitGroup::totalMentions)
                                                        .reversed())
                                        .thenComparing(
                                                Comparator.comparingDouble(
                                                                BenefitGroup::maxSimilarity)
                                                        .reversed()))
                        .toList();

        List<SellingPoint> results = new ArrayList<>(targetLimit);
        for (BenefitGroup group : rankedGroups) {
            if (results.size() >= targetLimit) {
                break;
            }
            results.add(buildSellingPoint(product, group));
        }

        if (results.size() < targetLimit && !grouped.containsKey("高性价比")) {
            SellingPoint pricePoint = matchPriceObjection(product, interaction.negativeComments());
            if (pricePoint != null) {
                results.add(pricePoint);
            }
        }
        return List.copyOf(results);
    }

    private SellingPoint buildSellingPoint(Product product, BenefitGroup group) {
        int score = groupScore(group, properties);
        String topic = product.name() + "-" + group.benefit();
        String feature = buildGroupFeature(product, group);
        String joinedQuestions = String.join(" / ", group.questions());
        String prefix;
        if (group.hasSemanticOnly()) {
            prefix = String.format(Locale.ROOT, "语义匹配商品卖点(相似度%.2f)：", group.maxSimilarity());
        } else if (group.hasSpamTrigger()) {
            prefix = "弹幕高频刷屏提问：";
        } else {
            prefix = "弹幕关注商品卖点提问：";
        }
        String triggerReason = truncate(prefix + joinedQuestions, 200);
        return new SellingPoint(
                topic, feature, group.benefit(), triggerReason, new MatchScore(score));
    }

    private SellingPoint matchPriceObjection(Product product, List<String> negativeComments) {
        List<String> matchedNegatives = new ArrayList<>();
        for (String negative : negativeComments) {
            if (containsAny(negative, PRICE_KEYWORDS)) {
                if (!matchedNegatives.contains(negative)) {
                    matchedNegatives.add(negative);
                }
                if (matchedNegatives.size() >= properties.getMaxQuestionsPerPoint()) {
                    break;
                }
            }
        }
        if (matchedNegatives.isEmpty()) {
            return null;
        }
        String feature =
                product.name()
                        + "（"
                        + product.spec()
                        + "，"
                        + product.price().amount()
                        + "元，"
                        + buildFeatureWithHighlights(product, matchedNegatives, "高性价比")
                        + "）";
        return new SellingPoint(
                product.name() + "-性价比回应",
                feature,
                "高性价比",
                truncate("观众反馈价格偏高：" + String.join(" / ", matchedNegatives), 200),
                new MatchScore(properties.getNegativePriceScore()));
    }

    private static int groupScore(BenefitGroup group, SellingPointProperties properties) {
        return group.hasSpamTrigger()
                ? properties.getSpamBaseScore()
                : properties.getNormalQuestionScore();
    }

    private static String buildGroupFeature(Product product, BenefitGroup group) {
        if (!group.semanticPassages().isEmpty()) {
            return String.join("；", group.semanticPassages()) + "；" + buildFeatureSummary(product);
        }
        return buildFeatureWithHighlights(product, group.questions(), group.benefit());
    }

    private static List<CandidateQuestion> extractCandidates(
            QuestionSignal signal, int maxEvaluated) {
        List<CandidateQuestion> candidates = new ArrayList<>();
        switch (signal) {
            case QuestionSignal.None() -> {}
            case QuestionSignal.Normal(List<HotQuestion> questions) -> {
                for (HotQuestion question : questions) {
                    if (candidates.size() >= maxEvaluated) {
                        break;
                    }
                    candidates.add(new CandidateQuestion(question, false));
                }
            }
            case QuestionSignal.Spam(HotQuestion trigger, List<HotQuestion> others) -> {
                candidates.add(new CandidateQuestion(trigger, true));
                for (HotQuestion other : others) {
                    if (candidates.size() >= maxEvaluated) {
                        break;
                    }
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
            Product product, List<String> questions, String matchedBenefit) {
        String base = buildFeatureSummary(product);
        List<String> highlights = product.highlights();
        if (highlights.isEmpty()) {
            return base;
        }
        List<String> prioritized = new ArrayList<>();
        for (String highlight : highlights) {
            if (highlightMatchesAnyContext(highlight, questions, matchedBenefit)) {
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

    private static boolean highlightMatchesAnyContext(
            String highlight, List<String> questions, String matchedBenefit) {
        if (matchedBenefit != null
                && !matchedBenefit.isBlank()
                && highlight.contains(matchedBenefit)) {
            return true;
        }
        for (String q : questions) {
            if (q != null && !q.isBlank() && hasTwoCharOverlap(q, highlight)) {
                return true;
            }
        }
        return false;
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

    private static final class BenefitGroup {

        private final String benefit;
        private final List<String> questions = new ArrayList<>();
        private final Set<String> semanticPassages = new LinkedHashSet<>();
        private int totalMentions;
        private boolean hasSpamTrigger;
        private boolean hasRuleHit;
        private double maxSimilarity;

        private BenefitGroup(String benefit) {
            this.benefit = benefit;
        }

        private void addRuleHit(CandidateQuestion candidate, int maxQuestions) {
            hasRuleHit = true;
            recordQuestion(candidate, maxQuestions);
        }

        private void addSemanticHit(
                CandidateQuestion candidate,
                EmbeddingSemanticMatcher.SemanticHit hit,
                int maxQuestions) {
            recordQuestion(candidate, maxQuestions);
            if (semanticPassages.size() < 2 && hit.matchedPassage() != null) {
                semanticPassages.add(hit.matchedPassage());
            }
            if (hit.similarity() > maxSimilarity) {
                maxSimilarity = hit.similarity();
            }
        }

        private void recordQuestion(CandidateQuestion candidate, int maxQuestions) {
            totalMentions += candidate.question().count();
            if (candidate.spam()) {
                hasSpamTrigger = true;
            }
            String text = candidate.question().text();
            if (!questions.contains(text) && questions.size() < maxQuestions) {
                questions.add(text);
            }
        }

        private String benefit() {
            return benefit;
        }

        private List<String> questions() {
            return questions;
        }

        private Set<String> semanticPassages() {
            return semanticPassages;
        }

        private int totalMentions() {
            return totalMentions;
        }

        private boolean hasSpamTrigger() {
            return hasSpamTrigger;
        }

        private boolean hasSemanticOnly() {
            return !hasRuleHit && !semanticPassages.isEmpty();
        }

        private double maxSimilarity() {
            return maxSimilarity;
        }
    }
}
