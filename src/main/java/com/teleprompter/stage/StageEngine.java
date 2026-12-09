package com.teleprompter.stage;

import com.teleprompter.interaction.InteractionResult;

public interface StageEngine {

    StageAdvice evaluate(LiveStatus status, InteractionResult interaction);
}
