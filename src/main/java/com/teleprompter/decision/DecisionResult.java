package com.teleprompter.decision;

public sealed interface DecisionResult permits SelectedAdvice, NoActionNeeded {
}
