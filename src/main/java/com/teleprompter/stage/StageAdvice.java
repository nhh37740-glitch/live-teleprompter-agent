package com.teleprompter.stage;

public sealed interface StageAdvice permits KeepCurrentStage, SwitchToNextStage {

    LiveStage currentStage();

    StageScore score();
}
