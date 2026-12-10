package com.teleprompter.pipeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.teleprompter.decision.AdviceSource;
import com.teleprompter.decision.LiveAdvice;
import com.teleprompter.decision.Priority;
import com.teleprompter.decision.PriorityScore;
import java.util.List;
import org.junit.jupiter.api.Test;

class MultiSellingPointMergeTest {

    @Test
    void mergeSellingPointCandidatesShouldBundleMultipleUncooledPointsWithMaxScore() {
        LiveAdvice bluetooth =
                new LiveAdvice(
                        AdviceSource.SELLING_POINT,
                        Priority.MEDIUM,
                        new PriorityScore(78),
                        "主动降噪蓝牙耳机-蓝牙5.4芯片",
                        "蓝牙5.4芯片，苹果iOS和安卓Android全兼容",
                        "语义匹配商品卖点(相似度0.72)：苹果安卓都通用吗？");
        LiveAdvice battery =
                new LiveAdvice(
                        AdviceSource.SELLING_POINT,
                        Priority.HIGH,
                        new PriorityScore(92),
                        "主动降噪蓝牙耳机-单耳续航9小时",
                        "单耳续航9小时，配充电仓总续航36小时",
                        "弹幕高频刷屏提问：充一次电能听多久？");

        List<AdviceOutPayload.AdviceCandidate> candidates =
                List.of(
                        new AdviceOutPayload.AdviceCandidate(
                                bluetooth, "SELLING_POINT:20001:蓝牙5.4芯片"),
                        new AdviceOutPayload.AdviceCandidate(
                                battery, "SELLING_POINT:20001:单耳续航9小时"));

        AdviceOutPayload payload =
                AdviceOutPayload.ofCandidates(AdviceSource.SELLING_POINT, candidates);
        assertEquals(2, payload.effectiveCandidates().size());

        LiveAdvice merged =
                DecisionCompliancePipelineNode.mergeSellingPointCandidates(
                        payload.effectiveCandidates());
        assertEquals(Priority.HIGH, merged.priority());
        assertEquals(92, merged.score().value());
        assertTrue(merged.topic().contains("蓝牙5.4芯片"));
        assertTrue(merged.topic().contains("单耳续航9小时"));
        assertTrue(merged.material().contains("苹果iOS和安卓Android全兼容"));
        assertTrue(merged.material().contains("总续航36小时"));
        assertTrue(merged.triggerReason().contains("苹果安卓都通用吗？"));
        assertTrue(merged.triggerReason().contains("充一次电能听多久？"));
    }
}
