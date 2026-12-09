package com.teleprompter.interaction;

import java.util.List;
import java.util.Objects;

public record InteractionResult(
        QuestionSignal questionSignal,
        List<String> negativeComments,
        boolean highPurchaseIntent) {

    public InteractionResult {
        Objects.requireNonNull(questionSignal, "questionSignal must not be null");
        Objects.requireNonNull(negativeComments, "negativeComments must not be null");
        negativeComments = List.copyOf(negativeComments);
    }
}
