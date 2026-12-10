package com.teleprompter.promptgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.teleprompter.decision.AdviceSource;
import com.teleprompter.decision.LiveAdvice;
import com.teleprompter.decision.Priority;
import com.teleprompter.decision.PriorityScore;
import com.teleprompter.decision.SelectedAdvice;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class OpenRouterPromptGeneratorTest {

    @Test
    void dashScopeRequestShouldUseConfiguredTemperatureAndEnableThinkingFalse() {
        PromptGenProperties props = new PromptGenProperties();
        props.setProvider("dashscope");
        props.setBaseUrl("https://dashscope.aliyuncs.com/compatible-mode/v1");
        props.setTemperature(0.7);
        props.setReasoningEnabled(false);

        OpenRouterPromptGenerator generator =
                new OpenRouterPromptGenerator(props, new ObjectMapper());
        Map<String, Object> body = generator.buildRequestBody("qwen3.8-flash", "测试输入", true);

        assertEquals(0.7, body.get("temperature"));
        assertEquals(Boolean.FALSE, body.get("enable_thinking"));
        assertFalse(body.containsKey("reasoning"));
    }

    @Test
    void openRouterRequestShouldUseReasoningDisabledFlag() {
        PromptGenProperties props = new PromptGenProperties();
        props.setProvider("openrouter");
        props.setBaseUrl("https://openrouter.ai/api/v1");
        props.setReasoningEnabled(false);

        OpenRouterPromptGenerator generator =
                new OpenRouterPromptGenerator(props, new ObjectMapper());
        Map<String, Object> body =
                generator.buildRequestBody("nvidia/nemotron-3.5-super-vl:free", "测试输入", true);

        assertEquals(0.7, body.get("temperature"));
        assertEquals(Map.of("enabled", false), body.get("reasoning"));
        assertFalse(body.containsKey("enable_thinking"));
    }

    @Test
    void stageSwitchWinnerShouldFuseDroppedSellingPointAndTargetStageGuide() {
        PromptGenProperties props = new PromptGenProperties();
        OpenRouterPromptGenerator generator =
                new OpenRouterPromptGenerator(props, new ObjectMapper());

        LiveAdvice stageWinner =
                new LiveAdvice(
                        AdviceSource.STAGE_ENGINE,
                        Priority.HIGH,
                        new PriorityScore(88),
                        "STAGE_SWITCH:CLOSING_SALE",
                        "从PRODUCT_PITCH切换至CLOSING_SALE",
                        "观众购买意向高涨，建议提前切入福利促单");
        LiveAdvice sellingDropped =
                new LiveAdvice(
                        AdviceSource.SELLING_POINT,
                        Priority.MEDIUM,
                        new PriorityScore(78),
                        "主动降噪蓝牙耳机-蓝牙5.4芯片",
                        "蓝牙5.4芯片，苹果iOS和安卓Android手机平板全兼容",
                        "语义匹配商品卖点(相似度0.72)：苹果安卓都通用吗？");

        String prompt =
                generator.buildUserPrompt(
                        new SelectedAdvice(stageWinner, List.of(sellingDropped), "阶段切换分更高"));

        assertTrue(prompt.contains("同步存在的观众热点提问与商品卖点"));
        assertTrue(prompt.contains("苹果安卓都通用吗？"));
        assertTrue(prompt.contains("蓝牙5.4芯片"));
        assertTrue(prompt.contains("目标阶段要做的事"));
        assertTrue(prompt.contains("福利促单"));
    }

    @Test
    void sellingPointWinnerWithoutSwitchShouldIncludeCurrentStageGuide() {
        PromptGenProperties props = new PromptGenProperties();
        props.setStageGuides(Map.of("PRODUCT_PITCH", "自定义产品讲解目标：拆解成分与实测对比"));
        OpenRouterPromptGenerator generator =
                new OpenRouterPromptGenerator(props, new ObjectMapper());

        LiveAdvice sellingWinner =
                new LiveAdvice(
                        AdviceSource.SELLING_POINT,
                        Priority.HIGH,
                        new PriorityScore(92),
                        "控油修护精华液-控油",
                        "核心成分与配置：水杨酸、烟酰胺；详细卖点：油皮混油皮T区出油克星",
                        "弹幕高频刷屏提问：油皮能用吗？");
        LiveAdvice stageKeep =
                new LiveAdvice(
                        AdviceSource.STAGE_ENGINE,
                        Priority.LOW,
                        new PriorityScore(30),
                        "STAGE_KEEP:PRODUCT_PITCH",
                        "当前直播节奏平稳，按既定流程继续讲解即可",
                        "保持当前阶段：PRODUCT_PITCH");

        String prompt =
                generator.buildUserPrompt(
                        new SelectedAdvice(sellingWinner, List.of(stageKeep), "卖点刷屏分更高"));

        assertTrue(prompt.contains("保持当前阶段（PRODUCT_PITCH）"));
        assertTrue(prompt.contains("自定义产品讲解目标：拆解成分与实测对比"));
        assertTrue(prompt.contains("紧密结合上述“当前阶段目标”"));
    }

    @Test
    void stageKeepWinnerWithDroppedSellingPointShouldNotRequestStageTransition() {
        PromptGenProperties props = new PromptGenProperties();
        OpenRouterPromptGenerator generator =
                new OpenRouterPromptGenerator(props, new ObjectMapper());

        LiveAdvice stageKeepWinner =
                new LiveAdvice(
                        AdviceSource.STAGE_ENGINE,
                        Priority.HIGH,
                        new PriorityScore(82),
                        "STAGE_KEEP:PRODUCT_PITCH",
                        "在线人气较高但点击率下滑，请立即抛互动话题与福利钩子引导观众停留点击",
                        "保持当前阶段：PRODUCT_PITCH");
        LiveAdvice sellingDropped =
                new LiveAdvice(
                        AdviceSource.SELLING_POINT,
                        Priority.MEDIUM,
                        new PriorityScore(78),
                        "控油修护精华液-控油",
                        "核心成分与配置：水杨酸、烟酰胺",
                        "弹幕关注商品卖点提问：油皮能用吗？");

        String prompt =
                generator.buildUserPrompt(
                        new SelectedAdvice(stageKeepWinner, List.of(sellingDropped), "互动拉停留分更高"));

        assertTrue(prompt.contains("请在保持当前阶段时一并回应"));
        assertTrue(prompt.contains("当前保持所在直播阶段不变"));
        assertFalse(prompt.contains("请先回应再切段"));
        assertFalse(prompt.contains("自然过渡到目标阶段"));
    }
}
