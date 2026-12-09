package com.teleprompter.promptgen;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.teleprompter.decision.AdviceSource;
import com.teleprompter.decision.LiveAdvice;
import com.teleprompter.decision.SelectedAdvice;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
@EnableConfigurationProperties(PromptGenProperties.class)
public class OpenRouterPromptGenerator implements PromptGenerator {

    private static final Logger log = LoggerFactory.getLogger(OpenRouterPromptGenerator.class);

    private static final String SYSTEM_PROMPT =
            """
            你是专业直播电商实时提词助手。请把输入的结构化决策提案润色为主播可直接照念的口语化提词，并严格遵守以下硬性规则：
            1. 严格合规：严禁使用中国《广告法》违禁词、极限词和医疗宣称（严禁出现：最强、最好、最佳、第一、全网最低、绝对、顶级、根治、治愈、治疗、消炎、立竿见影、国家级、100%有效等）。
            2. 严禁幻觉：只能基于输入素材中真实出现的成分、规格、价格、功效或阶段事实来表达，绝不编造任何未提供的参数、折扣金额、赠品或权威认证。
            3. 自然口语：suggestedScript 控制在 40~90 字，亲切有节奏，像真主播在镜头前说话；actionAdvice 给出 1 条具体动作或镜头引导建议（10~30 字）。
            4. 严格输出纯 JSON 对象（不要任何 Markdown 代码块或额外解释）：
            {"suggestedScript":"...","actionAdvice":"..."}
            """;

    private final PromptGenProperties properties;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public OpenRouterPromptGenerator(PromptGenProperties properties, ObjectMapper objectMapper) {
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        Duration timeout = Duration.ofSeconds(Math.max(5, properties.getTimeoutSeconds()));
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(timeout).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(timeout);
        this.restClient =
                RestClient.builder()
                        .baseUrl(properties.getBaseUrl())
                        .requestFactory(requestFactory)
                        .build();
    }

    @Override
    public DraftPrompt generate(SelectedAdvice advice) {
        Objects.requireNonNull(advice, "advice must not be null");
        if (!properties.isLiveEnabled()) {
            return generateLocalStub(advice);
        }
        return generateWithOpenRouter(advice);
    }

    private DraftPrompt generateLocalStub(SelectedAdvice advice) {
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
        String userPrompt =
                "提案来源："
                        + winner.source().name()
                        + "\n优先级："
                        + winner.priority().name()
                        + "\n主题："
                        + winner.topic()
                        + "\n可用真实素材（严禁超出此范围编造参数）："
                        + winner.material()
                        + "\n触发原因："
                        + winner.triggerReason()
                        + "\n仲裁说明："
                        + advice.arbitrationReason();

        List<String> candidateModels = buildCandidateModels();
        RuntimeException lastError = null;
        for (String model : candidateModels) {
            try {
                DraftPrompt generated = invokeModel(model, winner, userPrompt);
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

    private DraftPrompt invokeModel(String model, LiveAdvice winner, String userPrompt) {
        Map<String, Object> body =
                Map.of(
                        "model",
                        model,
                        "temperature",
                        0.3,
                        "max_tokens",
                        properties.getMaxTokens(),
                        "messages",
                        List.of(
                                Map.of("role", "system", "content", SYSTEM_PROMPT),
                                Map.of("role", "user", "content", userPrompt)));

        String rawResponse =
                restClient
                        .post()
                        .uri("/chat/completions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.getApiKey())
                        .header(
                                "HTTP-Referer",
                                "https://github.com/nhh37740-glitch/live-teleprompter-agent")
                        .header("X-Title", "live-teleprompter-agent")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(body)
                        .retrieve()
                        .body(String.class);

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
