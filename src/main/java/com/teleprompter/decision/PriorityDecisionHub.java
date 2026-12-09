package com.teleprompter.decision;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;

@Service
@EnableConfigurationProperties(DecisionProperties.class)
public class PriorityDecisionHub implements DecisionHub {

    private static final Comparator<LiveAdvice> ADVICE_ORDER =
            Comparator.comparingInt((LiveAdvice advice) -> priorityRank(advice.priority()))
                    .reversed()
                    .thenComparing(
                            Comparator.comparingInt(
                                            (LiveAdvice advice) -> advice.score().value())
                                    .reversed())
                    .thenComparingInt(advice -> sourceRank(advice.source()));

    private final DecisionProperties properties;

    public PriorityDecisionHub(DecisionProperties properties) {
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
    }

    @Override
    public DecisionResult decide(List<LiveAdvice> proposals) {
        if (proposals == null || proposals.isEmpty()) {
            return new NoActionNeeded("本轮无候选建议");
        }
        List<LiveAdvice> valid = proposals.stream().filter(Objects::nonNull).toList();
        List<LiveAdvice> actionable =
                valid.stream()
                        .filter(advice -> advice.score().value() >= properties.getMinActionScore())
                        .sorted(ADVICE_ORDER)
                        .toList();
        if (actionable.isEmpty()) {
            return new NoActionNeeded("候选建议均低于动作阈值（" + properties.getMinActionScore() + "分）");
        }

        LiveAdvice winner = actionable.getFirst();
        List<LiveAdvice> dropped = new ArrayList<>();
        boolean skippedWinner = false;
        for (LiveAdvice candidate : valid) {
            if (!skippedWinner && candidate.equals(winner)) {
                skippedWinner = true;
                continue;
            }
            dropped.add(candidate);
        }
        String arbitrationReason =
                "仲裁胜出："
                        + winner.source().name()
                        + "("
                        + winner.priority().name()
                        + "/"
                        + winner.score().value()
                        + "分)，淘汰 "
                        + dropped.size()
                        + " 条候选建议";
        return new SelectedAdvice(winner, dropped, arbitrationReason);
    }

    private static int priorityRank(Priority priority) {
        return switch (priority) {
            case HIGH -> 3;
            case MEDIUM -> 2;
            case LOW -> 1;
        };
    }

    private static int sourceRank(AdviceSource source) {
        return switch (source) {
            case SELLING_POINT -> 0;
            case STAGE_ENGINE -> 1;
        };
    }
}
