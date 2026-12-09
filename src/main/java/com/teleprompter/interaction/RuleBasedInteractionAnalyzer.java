package com.teleprompter.interaction;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;

@Service
@EnableConfigurationProperties(InteractionProperties.class)
public class RuleBasedInteractionAnalyzer implements InteractionAnalyzer {

    private final InteractionProperties properties;

    public RuleBasedInteractionAnalyzer(InteractionProperties properties) {
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
    }

    @Override
    public InteractionResult analyze(InteractionInput input) {
        Objects.requireNonNull(input, "input must not be null");

        QuestionSignal questionSignal = extractQuestionSignal(input.messages());
        List<String> negativeComments = extractNegativeComments(input);
        boolean highPurchaseIntent = evaluatePurchaseIntent(input);

        return new InteractionResult(questionSignal, negativeComments, highPurchaseIntent);
    }

    private QuestionSignal extractQuestionSignal(List<String> messages) {
        Map<String, QuestionCounter> counters = new LinkedHashMap<>();
        for (String message : messages) {
            if (!isQuestion(message)) {
                continue;
            }
            String normalized = normalizeQuestion(message);
            if (normalized.isEmpty()) {
                continue;
            }
            counters.computeIfAbsent(normalized, ignored -> new QuestionCounter(message))
                    .increment();
        }
        if (counters.isEmpty()) {
            return new QuestionSignal.None();
        }
        List<HotQuestion> ranked =
                counters.values().stream()
                        .sorted(Comparator.comparingInt(QuestionCounter::count).reversed())
                        .map(counter -> new HotQuestion(counter.representative(), counter.count()))
                        .toList();
        HotQuestion top = ranked.getFirst();
        if (top.count() >= properties.getSpamThreshold()) {
            List<HotQuestion> others =
                    ranked.size() > 1 ? ranked.subList(1, ranked.size()) : List.of();
            return new QuestionSignal.Spam(top, others);
        }
        return new QuestionSignal.Normal(ranked);
    }

    private List<String> extractNegativeComments(InteractionInput input) {
        List<String> negatives = new ArrayList<>();
        boolean hasHesitantMessage = false;
        for (String message : input.messages()) {
            if (containsAny(message, properties.getNegativeKeywords())) {
                negatives.add(message);
            }
            if (containsAny(message, properties.getHesitantKeywords())) {
                hasHesitantMessage = true;
            }
        }
        if (input.clickTrend() instanceof ClickTrend.Changed(Direction direction, Rate delta)
                && direction == Direction.DOWN
                && delta.value() >= properties.getDropClickDeltaThreshold()
                && (input.onlineUsers().value() >= properties.getDropOnlineUsersThreshold()
                        || hasHesitantMessage)) {
            negatives.add("点击率明显下滑（观众观望，需加强互动留人）");
        }
        return negatives;
    }

    private boolean evaluatePurchaseIntent(InteractionInput input) {
        int intentHits = 0;
        for (String message : input.messages()) {
            if (containsAny(message, properties.getIntentKeywords())) {
                intentHits++;
            }
        }
        if (intentHits >= properties.getHighIntentKeywordHits()) {
            return true;
        }
        if (input.conversionRate().value() >= properties.getHighIntentConversionRate()) {
            return true;
        }
        return input.clickTrend() instanceof ClickTrend.Changed(Direction direction, Rate delta)
                && direction == Direction.UP
                && delta.value() >= properties.getHighIntentClickDelta();
    }

    private boolean isQuestion(String message) {
        return containsAny(message, properties.getQuestionIndicators());
    }

    private static boolean containsAny(String text, List<String> keywords) {
        for (String keyword : keywords) {
            if (!keyword.isEmpty() && text.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeQuestion(String message) {
        return message.trim()
                .toLowerCase(Locale.ROOT)
                .replaceAll("[?？!！。，,\\s]+", "");
    }

    private static final class QuestionCounter {

        private final String representative;
        private int count;

        private QuestionCounter(String representative) {
            this.representative = representative;
        }

        private void increment() {
            this.count++;
        }

        private String representative() {
            return representative;
        }

        private int count() {
            return count;
        }
    }
}
