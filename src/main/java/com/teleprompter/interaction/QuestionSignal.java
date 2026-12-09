package com.teleprompter.interaction;

import java.util.List;
import java.util.Objects;

public sealed interface QuestionSignal
        permits QuestionSignal.None, QuestionSignal.Normal, QuestionSignal.Spam {

    record None() implements QuestionSignal {}

    record Normal(List<HotQuestion> questions) implements QuestionSignal {

        public Normal {
            Objects.requireNonNull(questions, "questions must not be null");
            questions = List.copyOf(questions);
            if (questions.isEmpty()) {
                throw new IllegalArgumentException("questions must not be empty");
            }
        }
    }

    record Spam(HotQuestion trigger, List<HotQuestion> others) implements QuestionSignal {

        public Spam {
            Objects.requireNonNull(trigger, "trigger must not be null");
            Objects.requireNonNull(others, "others must not be null");
            others = List.copyOf(others);
        }
    }
}
