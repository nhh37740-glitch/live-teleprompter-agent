package com.teleprompter.pipeline;

import com.teleprompter.interaction.HotQuestion;
import com.teleprompter.interaction.InteractionResult;
import com.teleprompter.interaction.QuestionSignal;
import com.teleprompter.stage.LiveStage;
import com.teleprompter.stage.LiveStatus;
import java.util.List;

public record InteractionOutPayload(
        String skuId,
        LiveStage currentStage,
        int elapsedSeconds,
        int plannedSeconds,
        String currentProductId,
        String questionSignalType,
        HotQuestionDto spamTrigger,
        List<HotQuestionDto> questions,
        List<String> negativeComments,
        boolean highPurchaseIntent) {

    public record HotQuestionDto(String text, int count) {

        static HotQuestionDto from(HotQuestion question) {
            return new HotQuestionDto(question.text(), question.count());
        }

        HotQuestion toDomain() {
            return new HotQuestion(text, count);
        }
    }

    public static InteractionOutPayload from(
            String skuId, LiveStatus status, InteractionResult result) {
        return switch (result.questionSignal()) {
            case QuestionSignal.None() ->
                    new InteractionOutPayload(
                            skuId,
                            status.currentStage(),
                            status.elapsedSeconds(),
                            status.plannedSeconds(),
                            status.currentProductId(),
                            "NONE",
                            null,
                            List.of(),
                            result.negativeComments(),
                            result.highPurchaseIntent());
            case QuestionSignal.Normal(List<HotQuestion> hotQuestions) ->
                    new InteractionOutPayload(
                            skuId,
                            status.currentStage(),
                            status.elapsedSeconds(),
                            status.plannedSeconds(),
                            status.currentProductId(),
                            "NORMAL",
                            null,
                            hotQuestions.stream().map(HotQuestionDto::from).toList(),
                            result.negativeComments(),
                            result.highPurchaseIntent());
            case QuestionSignal.Spam(HotQuestion trigger, List<HotQuestion> others) ->
                    new InteractionOutPayload(
                            skuId,
                            status.currentStage(),
                            status.elapsedSeconds(),
                            status.plannedSeconds(),
                            status.currentProductId(),
                            "SPAM",
                            HotQuestionDto.from(trigger),
                            others.stream().map(HotQuestionDto::from).toList(),
                            result.negativeComments(),
                            result.highPurchaseIntent());
        };
    }

    public LiveStatus toLiveStatus() {
        return new LiveStatus(currentStage, elapsedSeconds, plannedSeconds, currentProductId);
    }

    public InteractionResult toInteractionResult() {
        List<HotQuestion> domainQuestions =
                questions == null
                        ? List.of()
                        : questions.stream().map(HotQuestionDto::toDomain).toList();
        QuestionSignal signal =
                switch (questionSignalType) {
                    case "NONE" -> new QuestionSignal.None();
                    case "NORMAL" -> new QuestionSignal.Normal(domainQuestions);
                    case "SPAM" -> {
                        if (spamTrigger == null) {
                            throw new IllegalStateException("spamTrigger must not be null");
                        }
                        yield new QuestionSignal.Spam(spamTrigger.toDomain(), domainQuestions);
                    }
                    default ->
                            throw new IllegalArgumentException(
                                    "Unknown questionSignalType: " + questionSignalType);
                };
        return new InteractionResult(
                signal,
                negativeComments == null ? List.of() : negativeComments,
                highPurchaseIntent);
    }
}
