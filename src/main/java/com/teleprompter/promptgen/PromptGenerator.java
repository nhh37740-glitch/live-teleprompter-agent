package com.teleprompter.promptgen;

import com.teleprompter.decision.SelectedAdvice;

public interface PromptGenerator {

    DraftPrompt generate(SelectedAdvice advice);
}
