package com.teleprompter.pipeline;

import com.teleprompter.compliance.ComplianceGuard;
import com.teleprompter.compliance.PassedCompliance;
import com.teleprompter.decision.DecisionHub;
import com.teleprompter.decision.NoActionNeeded;
import com.teleprompter.interaction.InteractionAnalyzer;
import com.teleprompter.interaction.InteractionResult;
import com.teleprompter.interaction.QuestionSignal;
import com.teleprompter.promptgen.DraftPrompt;
import com.teleprompter.promptgen.PromptGenerator;
import com.teleprompter.sellingpoint.NoSellingPointMatch;
import com.teleprompter.sellingpoint.SellingPointMatcher;
import com.teleprompter.stage.KeepCurrentStage;
import com.teleprompter.stage.StageEngine;
import com.teleprompter.stage.StageScore;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(LlmProperties.class)
public class PlaceholderDomainBeansConfig {

    @Bean
    @ConditionalOnMissingBean(InteractionAnalyzer.class)
    public InteractionAnalyzer placeholderInteractionAnalyzer() {
        return input -> new InteractionResult(new QuestionSignal.None(), List.of(), false);
    }

    @Bean
    @ConditionalOnMissingBean(SellingPointMatcher.class)
    public SellingPointMatcher placeholderSellingPointMatcher() {
        return (product, interaction) -> new NoSellingPointMatch("placeholder implementation");
    }

    @Bean
    @ConditionalOnMissingBean(StageEngine.class)
    public StageEngine placeholderStageEngine() {
        return (status, interaction) ->
                new KeepCurrentStage(status.currentStage(), "保持当前直播节奏（占位实现）", new StageScore(50));
    }

    @Bean
    @ConditionalOnMissingBean(DecisionHub.class)
    public DecisionHub placeholderDecisionHub() {
        return proposals -> new NoActionNeeded("placeholder implementation");
    }

    @Bean
    @ConditionalOnMissingBean(PromptGenerator.class)
    public PromptGenerator placeholderPromptGenerator() {
        return advice ->
                new DraftPrompt(
                        advice.winner().priority(),
                        advice.winner().material(),
                        "按当前节奏自然口播（占位实现）",
                        advice.winner().triggerReason());
    }

    @Bean
    @ConditionalOnMissingBean(ComplianceGuard.class)
    public ComplianceGuard placeholderComplianceGuard() {
        return PassedCompliance::new;
    }
}
