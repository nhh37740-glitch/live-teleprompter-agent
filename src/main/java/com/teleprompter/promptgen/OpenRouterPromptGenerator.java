package com.teleprompter.promptgen;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.teleprompter.decision.AdviceSource;
import com.teleprompter.decision.LiveAdvice;
import com.teleprompter.decision.SelectedAdvice;
import jakarta.annotation.PreDestroy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;

@Service
@EnableConfigurationProperties(PromptGenProperties.class)
public class OpenRouterPromptGenerator implements PromptGenerator {

    private static final Logger log = LoggerFactory.getLogger(OpenRouterPromptGenerator.class);

    private static final String SYSTEM_PROMPT =
            """
            你是专业直播电商实时提词助手。请把输入的结构化决策提案与协同上下文，润色为主播可直接照念的口语化提词，并严格遵守以下硬性规则：
            1. 严格合规：严禁使用中国《广告法》违禁词、极限词和医疗宣称（严禁出现：最强、最好、最佳、第一、全网最低、绝对、顶级、根治、治愈、治疗、消炎、立竿见影、国家级、100%有效等）。
            2. 严禁幻觉：只能基于输入素材中真实出现的成分、规格、价格、功效、详细卖点或阶段事实来表达，绝不编造任何未提供的参数、折扣金额、赠品或权威认证。
            3. 上下文融合与多点串答：
               - 若输入包含多个未冷却卖点及对应观众提问（1~3个），请把这些观众关心的点自然融合成一段流畅口播，绝不生硬罗列“第一、第二、第三”或写成说明书。
               - 若需要切换阶段且同时存在热点卖点/观众提问，请先用真实商品卖点简洁回应观众问题，再顺势自然过渡到下一阶段。
               - 若保持当前阶段，请严格结合“当前阶段目标”来组织卖点回应（例如讲解期侧重讲透细节、促单期答完顺势引导下单、预热期侧重互动留人）。
            4. 表达自然不套话：单卖点 suggestedScript 控制在 45~90 字，多卖点融合串答控制在 65~120 字，像真主播现场说话；避免反复使用“家人们/姐妹们/手慢无”等陈旧固定开场白，按具体问题与商品特点灵活换角度切入；actionAdvice 给出 1 条具体动作或镜头引导建议（10~30 字）。
            5. 严格输出纯 JSON 对象（不要任何 Markdown 代码块或额外解释）：
            {"suggestedScript":"...","actionAdvice":"..."}
            """;

    private final PromptGenProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public OpenRouterPromptGenerator(PromptGenProperties properties, ObjectMapper objectMapper) {
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.httpClient =
                HttpClient.newBuilder()
                        .connectTimeout(
                                Duration.ofMillis(Math.max(100L, properties.getTimeoutMs())))
                        .build();
    }

    @PreDestroy
    void shutdown() {
        httpClient.shutdownNow();
    }

    @Override
    public DraftPrompt generate(SelectedAdvice advice) {
        Objects.requireNonNull(advice, "advice must not be null");
        if (!properties.isLiveEnabled()) {
            return buildFallbackDraft(advice);
        }
        return generateWithOpenRouter(advice);
    }

    public static DraftPrompt buildFallbackDraft(SelectedAdvice advice) {
        Objects.requireNonNull(advice, "advice must not be null");
        LiveAdvice winner = advice.winner();
        if (winner.source() == AdviceSource.SELLING_POINT) {
            String script =
                    "家人们看过来！针对大家关心的【"
                            + winner.topic()
                            + "】，这款重点亮点是"
                            + winner.material()
                            + "，想体验的直接看下方小黄车！";
            String action = "举起商品正对镜头展示质地与标签，同时手势引导点击下方小黄车";
            return new DraftPrompt(winner.priority(), script, action, winner.triggerReason());
        }
        String script =
                "家人们节奏跟上！" + winner.material() + "，" + winner.triggerReason() + "，评论区扣 1 告诉我你的需求！";
        String action = "面向镜头加快语速互动，配合手势引导观众关注当前环节或一号链接";
        return new DraftPrompt(winner.priority(), script, action, winner.triggerReason());
    }

    private DraftPrompt generateWithOpenRouter(SelectedAdvice advice) {
        LiveAdvice winner = advice.winner();
        String userPrompt = buildUserPrompt(advice);

        long budgetMs = Math.max(100L, properties.getTimeoutMs());
        long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(budgetMs);
        List<String> candidateModels = buildCandidateModels();
        RuntimeException lastError = null;
        for (String model : candidateModels) {
            long remainingMs = TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime());
            if (remainingMs <= 0L) {
                throw new IllegalStateException(
                        "OpenRouter timeout budget exceeded (" + budgetMs + "ms)", lastError);
            }
            try {
                DraftPrompt generated = invokeModel(model, winner, userPrompt, remainingMs);
                log.info("Generated teleprompter draft via OpenRouter model={}", model);
                return generated;
            } catch (RuntimeException ex) {
                lastError = ex;
                log.warn(
                        "OpenRouter model={} failed ({}), trying next candidate",
                        model,
                        ex.getMessage());
            }
        }
        throw new IllegalStateException(
                "All OpenRouter candidate models failed: " + candidateModels, lastError);
    }

    private DraftPrompt invokeModel(
            String model, LiveAdvice winner, String userPrompt, long timeoutMs) {
        return invokeModel(model, winner, userPrompt, timeoutMs, !properties.isReasoningEnabled());
    }

    Map<String, Object> buildRequestBody(
            String model, String userPrompt, boolean disableReasoning) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("temperature", properties.getTemperature());
        body.put("max_tokens", properties.getMaxTokens());
        if (disableReasoning) {
            if (isDashScopeEndpoint()) {
                body.put("enable_thinking", false);
            } else {
                body.put("reasoning", Map.of("enabled", false));
            }
        }
        body.put(
                "messages",
                List.of(
                        Map.of("role", "system", "content", SYSTEM_PROMPT),
                        Map.of("role", "user", "content", userPrompt)));
        return body;
    }

    String buildUserPrompt(SelectedAdvice advice) {
        LiveAdvice winner = advice.winner();
        LiveAdvice sellingAdvice = findAdviceBySource(advice, AdviceSource.SELLING_POINT);
        LiveAdvice stageAdvice = findAdviceBySource(advice, AdviceSource.STAGE_ENGINE);

        StringBuilder sb = new StringBuilder();
        sb.append("【主决策提案】\n")
                .append("提案来源：")
                .append(winner.source().name())
                .append("\n优先级：")
                .append(winner.priority().name())
                .append("\n主题：")
                .append(winner.topic())
                .append("\n可用真实素材（严禁超出此范围编造参数）：")
                .append(winner.material())
                .append("\n触发原因：")
                .append(winner.triggerReason())
                .append("\n仲裁说明：")
                .append(advice.arbitrationReason());

        if (stageAdvice != null) {
            appendStageContext(sb, stageAdvice, winner.source() == AdviceSource.STAGE_ENGINE);
        }

        boolean stageWinnerIsSwitch =
                stageAdvice != null
                        && winner.source() == AdviceSource.STAGE_ENGINE
                        && isStageSwitch(stageAdvice);

        if (winner.source() == AdviceSource.STAGE_ENGINE && sellingAdvice != null) {
            String heading =
                    stageWinnerIsSwitch
                            ? "\n\n【同步存在的观众热点提问与商品卖点（请先回应再切段）】\n"
                            : "\n\n【同步存在的观众热点提问与商品卖点（请在保持当前阶段时一并回应）】\n";
            sb.append(heading)
                    .append("卖点主题：")
                    .append(sellingAdvice.topic())
                    .append("\n观众触发原因：")
                    .append(sellingAdvice.triggerReason())
                    .append("\n商品真实卖点素材：")
                    .append(sellingAdvice.material());
        }

        sb.append("\n\n【生成执行要求】\n");
        if (stageWinnerIsSwitch && sellingAdvice != null) {
            sb.append("当前需要切换直播阶段，且观众正在关注上述热点问题。请先用商品真实卖点把热点问题回应到位，再自然过渡到目标阶段。");
        } else if (winner.source() == AdviceSource.STAGE_ENGINE && sellingAdvice != null) {
            sb.append("当前保持所在直播阶段不变，请结合上述当前阶段目标与节奏提示，一并用商品真实卖点回应观众的热点问题。");
        } else if (winner.source() == AdviceSource.SELLING_POINT && stageAdvice != null) {
            if (isStageSwitch(stageAdvice)) {
                sb.append("以回应当前商品卖点热点为主，同时可轻带出即将切换阶段的预告，做到节奏连贯。");
            } else {
                sb.append("当前保持所在直播阶段不变，请紧密结合上述“当前阶段目标”来回应观众的卖点提问或价格顾虑。");
            }
        } else {
            sb.append("请严格结合上述真实素材与阶段目标，生成自然口语化的主播提词。");
        }
        return sb.toString();
    }

    private void appendStageContext(
            StringBuilder sb, LiveAdvice stageAdvice, boolean stageIsWinner) {
        String topic = stageAdvice.topic();
        sb.append("\n\n【直播阶段上下文】\n");
        if (isStageSwitch(stageAdvice)) {
            String nextStage = extractStageCode(topic, "STAGE_SWITCH:");
            String currentStage = extractFromStage(stageAdvice.material());
            sb.append("阶段动作：切换阶段（")
                    .append(stageAdvice.material())
                    .append("）\n阶段触发原因：")
                    .append(stageAdvice.triggerReason());
            String currentGuide = properties.guideForStage(currentStage);
            if (!currentGuide.isBlank()) {
                sb.append("\n原阶段参考：").append(currentGuide);
            }
            String nextGuide = properties.guideForStage(nextStage);
            if (!nextGuide.isBlank()) {
                sb.append("\n目标阶段要做的事：").append(nextGuide);
            }
        } else {
            String currentStage = extractStageCode(topic, "STAGE_KEEP:");
            sb.append("阶段动作：保持当前阶段（")
                    .append(currentStage.isBlank() ? topic : currentStage)
                    .append("）\n阶段节奏提示：")
                    .append(stageAdvice.material());
            String currentGuide = properties.guideForStage(currentStage);
            if (!currentGuide.isBlank()) {
                sb.append("\n当前阶段要做的事：").append(currentGuide);
            }
            if (!stageIsWinner) {
                sb.append("\n（说明：本轮无需切换阶段，请在保持本阶段目标的前提下回应观众。）");
            }
        }
    }

    private static LiveAdvice findAdviceBySource(SelectedAdvice advice, AdviceSource source) {
        if (advice.winner().source() == source) {
            return advice.winner();
        }
        for (LiveAdvice dropped : advice.dropped()) {
            if (dropped.source() == source) {
                return dropped;
            }
        }
        return null;
    }

    private static boolean isStageSwitch(LiveAdvice stageAdvice) {
        return stageAdvice.topic().startsWith("STAGE_SWITCH:");
    }

    private static String extractStageCode(String topic, String prefix) {
        if (topic == null || !topic.startsWith(prefix)) {
            return "";
        }
        return topic.substring(prefix.length()).trim();
    }

    private static String extractFromStage(String material) {
        if (material == null) {
            return "";
        }
        int start = material.indexOf('从');
        int end = material.indexOf("切换至");
        if (start >= 0 && end > start + 1) {
            return material.substring(start + 1, end).trim();
        }
        return "";
    }

    private boolean isDashScopeEndpoint() {
        String provider = properties.getProvider();
        if (provider != null && provider.trim().equalsIgnoreCase("dashscope")) {
            return true;
        }
        String baseUrl = properties.getBaseUrl();
        return baseUrl != null && baseUrl.toLowerCase(Locale.ROOT).contains("dashscope");
    }

    private DraftPrompt invokeModel(
            String model,
            LiveAdvice winner,
            String userPrompt,
            long timeoutMs,
            boolean disableReasoning) {
        Map<String, Object> body = buildRequestBody(model, userPrompt, disableReasoning);

        String requestJson;
        try {
            requestJson = objectMapper.writeValueAsString(body);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize OpenRouter request body", ex);
        }

        long startNanos = System.nanoTime();
        long effectiveTimeoutMs = Math.max(100L, timeoutMs);
        URI endpoint = resolveCompletionsUri(properties.getBaseUrl());
        HttpRequest request =
                HttpRequest.newBuilder(endpoint)
                        .timeout(Duration.ofMillis(effectiveTimeoutMs))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.getApiKey())
                        .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .header(
                                "HTTP-Referer",
                                "https://github.com/nhh37740-glitch/live-teleprompter-agent")
                        .header("X-Title", "live-teleprompter-agent")
                        .POST(
                                HttpRequest.BodyPublishers.ofString(
                                        requestJson, StandardCharsets.UTF_8))
                        .build();

        CompletableFuture<HttpResponse<String>> future =
                httpClient.sendAsync(
                        request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        HttpResponse<String> response;
        try {
            response = future.get(effectiveTimeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException ex) {
            future.cancel(true);
            throw new IllegalStateException(
                    "OpenRouter timeout after " + effectiveTimeoutMs + "ms for model " + model, ex);
        } catch (InterruptedException ex) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw new IllegalStateException(
                    "Interrupted while calling OpenRouter model " + model, ex);
        } catch (ExecutionException ex) {
            throw new IllegalStateException(
                    "OpenRouter I/O or execution error for model " + model, ex.getCause());
        }

        int statusCode = response.statusCode();
        String rawResponse = response.body();
        if (statusCode == 400
                && disableReasoning
                && rawResponse != null
                && (rawResponse.toLowerCase(Locale.ROOT).contains("reasoning")
                        || rawResponse.toLowerCase(Locale.ROOT).contains("enable_thinking"))) {
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
            long remainingMs = effectiveTimeoutMs - elapsedMs;
            if (remainingMs > 100L) {
                return invokeModel(model, winner, userPrompt, remainingMs, false);
            }
        }
        if (statusCode == 429 || statusCode >= 500 || statusCode < 200 || statusCode >= 300) {
            throw new IllegalStateException(
                    "OpenRouter HTTP " + statusCode + " for model " + model);
        }
        if (rawResponse == null || rawResponse.isBlank()) {
            throw new IllegalStateException("Empty HTTP body from OpenRouter model " + model);
        }

        try {
            JsonNode root = objectMapper.readTree(rawResponse);
            String content =
                    root.path("choices").path(0).path("message").path("content").asText("");
            String jsonObject = extractJsonObject(content);
            JsonNode parsed = objectMapper.readTree(jsonObject);
            String script = parsed.path("suggestedScript").asText("").trim();
            String action = parsed.path("actionAdvice").asText("").trim();
            if (script.isBlank() || action.isBlank()) {
                throw new IllegalStateException(
                        "Missing suggestedScript/actionAdvice in model output: " + content);
            }
            return new DraftPrompt(winner.priority(), script, action, winner.triggerReason());
        } catch (Exception ex) {
            throw new IllegalStateException(
                    "Failed to parse OpenRouter response from model " + model, ex);
        }
    }

    private static URI resolveCompletionsUri(String baseUrl) {
        String normalized = baseUrl == null ? "" : baseUrl.trim();
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return URI.create(normalized + "/chat/completions");
    }

    private List<String> buildCandidateModels() {
        Set<String> models = new LinkedHashSet<>();
        if (properties.getModel() != null && !properties.getModel().isBlank()) {
            models.add(properties.getModel().trim());
        }
        for (String fallback : properties.getFallbackModels()) {
            if (fallback != null && !fallback.isBlank()) {
                models.add(fallback.trim());
            }
        }
        return new ArrayList<>(models);
    }

    private static String extractJsonObject(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException("Model returned empty message content");
        }
        String trimmed = raw.trim();
        int start = trimmed.indexOf('{');
        int end = trimmed.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new IllegalStateException("No JSON object found in content: " + trimmed);
        }
        return trimmed.substring(start, end + 1);
    }
}
