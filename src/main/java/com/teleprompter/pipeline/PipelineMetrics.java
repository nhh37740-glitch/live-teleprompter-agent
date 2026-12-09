package com.teleprompter.pipeline;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;

@Component
public class PipelineMetrics {

    public static final String METRIC_NODE_LATENCY = "teleprompter.node.latency";
    public static final String METRIC_LLM_FALLBACK_COUNT = "teleprompter.llm.fallback.count";
    public static final String METRIC_COMPLIANCE_REPLACED_COUNT =
            "teleprompter.compliance.replaced.count";

    public static final String TAG_NODE = "node";
    public static final String NODE_INTERACTION = "interaction";
    public static final String NODE_SELLING_POINT = "sellingpoint";
    public static final String NODE_STAGE = "stage";
    public static final String NODE_DECISION = "decision";
    public static final String NODE_LLM = "llm";
    public static final String NODE_COMPLIANCE = "compliance";

    private final MeterRegistry meterRegistry;
    private final Map<String, Timer> nodeTimers;
    private final Counter llmFallbackCounter;
    private final Counter complianceReplacedCounter;

    public PipelineMetrics(MeterRegistry meterRegistry) {
        this.meterRegistry =
                Objects.requireNonNull(meterRegistry, "meterRegistry must not be null");
        this.nodeTimers =
                Map.of(
                        NODE_INTERACTION,
                        registerNodeTimer(NODE_INTERACTION),
                        NODE_SELLING_POINT,
                        registerNodeTimer(NODE_SELLING_POINT),
                        NODE_STAGE,
                        registerNodeTimer(NODE_STAGE),
                        NODE_DECISION,
                        registerNodeTimer(NODE_DECISION),
                        NODE_LLM,
                        registerNodeTimer(NODE_LLM),
                        NODE_COMPLIANCE,
                        registerNodeTimer(NODE_COMPLIANCE));
        this.llmFallbackCounter =
                Counter.builder(METRIC_LLM_FALLBACK_COUNT)
                        .description("Total number of LLM fallbacks to local script")
                        .register(meterRegistry);
        this.complianceReplacedCounter =
                Counter.builder(METRIC_COMPLIANCE_REPLACED_COUNT)
                        .description("Total number of scripts where banned words were replaced")
                        .register(meterRegistry);
    }

    public void recordNodeLatency(String nodeName, long elapsedNanos) {
        Timer timer = nodeTimers.get(nodeName);
        if (timer == null) {
            timer = registerNodeTimer(nodeName);
        }
        timer.record(Math.max(0L, elapsedNanos), TimeUnit.NANOSECONDS);
    }

    public void incrementLlmFallback() {
        llmFallbackCounter.increment();
    }

    public void incrementComplianceReplaced() {
        complianceReplacedCounter.increment();
    }

    private Timer registerNodeTimer(String nodeName) {
        return Timer.builder(METRIC_NODE_LATENCY)
                .description("Processing latency of a teleprompter pipeline node")
                .tag(TAG_NODE, nodeName)
                .register(meterRegistry);
    }
}
