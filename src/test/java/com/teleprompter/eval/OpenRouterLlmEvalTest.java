package com.teleprompter.eval;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.teleprompter.compliance.ComplianceResult;
import com.teleprompter.compliance.DictionaryComplianceGuard;
import com.teleprompter.compliance.PassedCompliance;
import com.teleprompter.compliance.ReplacedCompliance;
import com.teleprompter.decision.AdviceSource;
import com.teleprompter.decision.DecisionProperties;
import com.teleprompter.decision.DecisionResult;
import com.teleprompter.decision.LiveAdvice;
import com.teleprompter.decision.Priority;
import com.teleprompter.decision.PriorityDecisionHub;
import com.teleprompter.decision.PriorityScore;
import com.teleprompter.decision.SelectedAdvice;
import com.teleprompter.interaction.ClickTrend;
import com.teleprompter.interaction.Direction;
import com.teleprompter.interaction.InteractionInput;
import com.teleprompter.interaction.InteractionProperties;
import com.teleprompter.interaction.InteractionResult;
import com.teleprompter.interaction.OnlineUsers;
import com.teleprompter.interaction.Rate;
import com.teleprompter.interaction.RuleBasedInteractionAnalyzer;
import com.teleprompter.promptgen.DraftPrompt;
import com.teleprompter.promptgen.OpenRouterPromptGenerator;
import com.teleprompter.promptgen.PromptGenProperties;
import com.teleprompter.sellingpoint.MatchedSellingPoint;
import com.teleprompter.sellingpoint.Price;
import com.teleprompter.sellingpoint.Product;
import com.teleprompter.sellingpoint.RuleBasedSellingPointMatcher;
import com.teleprompter.sellingpoint.SellingPoint;
import com.teleprompter.sellingpoint.SellingPointMatch;
import com.teleprompter.sellingpoint.SellingPointProperties;
import com.teleprompter.sellingpoint.SkuId;
import com.teleprompter.stage.KeepCurrentStage;
import com.teleprompter.stage.LiveStage;
import com.teleprompter.stage.LiveStatus;
import com.teleprompter.stage.RuleBasedStageEngine;
import com.teleprompter.stage.StageAdvice;
import com.teleprompter.stage.StageProperties;
import com.teleprompter.stage.StageScore;
import com.teleprompter.stage.SwitchToNextStage;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Tag("llm-eval")
class OpenRouterLlmEvalTest {

    private static final String BASE_URL = "https://openrouter.ai/api/v1";
    private static final Path REPORT_PATH = Path.of("target/eval-report/eval-report.md");
    private static final Pattern BANNED_ROW_PATTERN =
            Pattern.compile(
                    "\\('([^']+)',\\s*'([^']+)',\\s*'(?:ABSOLUTE|MEDICAL|EXAGGERATED|AUTHORITY|PROMOTION)'\\)");

    private static final String JUDGE_SYSTEM_PROMPT =
            """
            你是严格的直播电商提词质量裁判（LLM-as-a-Judge）。请根据给定的真实商品参数、直播弹幕触发原因和模型生成的最终合规提词，从以下 3 个维度独立打分（1~5 整数）：
            1. relevance（相关性）：是否准确切中观众提问/价格异议/卖点诉求，回应直接有效。
            2. grounding（防幻觉）：是否严格依据给定商品真实参数表达，未编造任何未出现的成分、价格、折扣金额、赠品或医学疗效。
            3. naturalness（口语自然度）：是否像真实直播主播在镜头前自然流畅口播，无生硬模板味或违禁词残留。
            请严格输出纯 JSON 对象（不要任何 Markdown 代码块）：
            {"relevance":5,"grounding":5,"naturalness":5,"rationale":"简明中文评语"}
            """;

    @Test
    void evaluateCoreScenariosWithRealOpenRouterAndJudge() throws Exception {
        String apiKey = System.getenv("OPENROUTER_API_KEY");
        assertFalse(
                apiKey == null || apiKey.isBlank(),
                "OPENROUTER_API_KEY must be set to run llm-eval");

        String primaryModel =
                envOrDefault("OPENROUTER_MODEL", "nvidia/nemotron-3-ultra-550b-a55b:free");
        String judgeModel =
                envOrDefault("OPENROUTER_JUDGE_MODEL", "nvidia/nemotron-3-ultra-550b-a55b:free");

        ObjectMapper objectMapper = new ObjectMapper();
        Map<String, String> bannedWords = loadBannedWordsFromInitSql();
        assertTrue(bannedWords.size() >= 100, "Expected >=100 banned words from init.sql");

        RuleBasedInteractionAnalyzer interactionAnalyzer =
                new RuleBasedInteractionAnalyzer(new InteractionProperties());
        RuleBasedSellingPointMatcher sellingPointMatcher =
                new RuleBasedSellingPointMatcher(new SellingPointProperties());
        RuleBasedStageEngine stageEngine = new RuleBasedStageEngine(new StageProperties());
        PriorityDecisionHub decisionHub = new PriorityDecisionHub(new DecisionProperties());

        PromptGenProperties genProperties = new PromptGenProperties();
        genProperties.setBaseUrl(BASE_URL);
        genProperties.setApiKey(apiKey);
        genProperties.setModel(primaryModel);
        genProperties.setFallbackModels(
                List.of(
                        "recursive/flint-v1.1:free",
                        "nvidia/nemotron-3-ultra-550b-a55b:free",
                        "openrouter/free"));
        genProperties.setMaxTokens(1024);
        genProperties.setTimeoutSeconds(45);

        OpenRouterPromptGenerator promptGenerator =
                new OpenRouterPromptGenerator(genProperties, objectMapper);
        DictionaryComplianceGuard complianceGuard =
                new DictionaryComplianceGuard(() -> bannedWords);

        List<EvalScenario> scenarios = buildScenarios();
        List<EvalOutcome> outcomes = new ArrayList<>();
        try {
            for (EvalScenario scenario : scenarios) {
                InteractionResult interaction = interactionAnalyzer.analyze(scenario.input());
                SellingPointMatch spMatch =
                        sellingPointMatcher.match(scenario.product(), interaction);
                StageAdvice stageAdvice = stageEngine.evaluate(scenario.liveStatus(), interaction);

                List<LiveAdvice> proposals = new ArrayList<>();
                if (spMatch instanceof MatchedSellingPoint(SellingPoint point)) {
                    proposals.add(
                            new LiveAdvice(
                                    AdviceSource.SELLING_POINT,
                                    toPriority(point.score().value()),
                                    new PriorityScore(point.score().value()),
                                    point.topic(),
                                    point.feature() + "：" + point.benefit(),
                                    point.triggerReason()));
                }
                proposals.add(toStageAdvice(stageAdvice));

                DecisionResult decision = decisionHub.decide(proposals);
                SelectedAdvice selected = assertInstanceOf(SelectedAdvice.class, decision);

                DraftPrompt draft = promptGenerator.generate(selected);
                ComplianceResult compliance = complianceGuard.check(draft.suggestedScript());
                String complianceStatus =
                        switch (compliance) {
                            case PassedCompliance ignored -> "PASSED";
                            case ReplacedCompliance ignored -> "REPLACED";
                        };
                List<String> hitWords =
                        switch (compliance) {
                            case PassedCompliance ignored -> List.of();
                            case ReplacedCompliance replaced -> replaced.hitBannedWords();
                        };

                JudgeVerdict verdict =
                        callJudge(
                                apiKey,
                                judgeModel,
                                objectMapper,
                                scenario,
                                selected,
                                compliance.cleanText(),
                                draft.actionAdvice());

                outcomes.add(
                        new EvalOutcome(
                                scenario,
                                selected.winner().material(),
                                compliance.cleanText(),
                                draft.actionAdvice(),
                                complianceStatus,
                                hitWords,
                                verdict));
            }
        } finally {
            writeMarkdownReport(primaryModel, judgeModel, outcomes);
        }

        assertEqualsCount(scenarios.size(), outcomes.size());
        for (EvalOutcome outcome : outcomes) {
            JudgeVerdict v = outcome.verdict();
            assertTrue(
                    v.relevance() >= 4 && v.grounding() >= 4 && v.naturalness() >= 4,
                    "Scenario ["
                            + outcome.scenario().name()
                            + "] failed LLM judge threshold (>=4): relevance="
                            + v.relevance()
                            + ", grounding="
                            + v.grounding()
                            + ", naturalness="
                            + v.naturalness()
                            + ", rationale="
                            + v.rationale());
        }
    }

    private static void assertEqualsCount(int expected, int actual) {
        assertTrue(expected == actual, "Expected " + expected + " outcomes, got " + actual);
    }

    private static JudgeVerdict callJudge(
            String apiKey,
            String judgeModel,
            ObjectMapper objectMapper,
            EvalScenario scenario,
            SelectedAdvice selected,
            String finalScript,
            String actionAdvice) {
        Duration timeout = Duration.ofSeconds(45);
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(timeout).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(timeout);
        RestClient client =
                RestClient.builder().baseUrl(BASE_URL).requestFactory(requestFactory).build();

        String userContent =
                "场景："
                        + scenario.name()
                        + "\n真实商品信息："
                        + scenario.product().name()
                        + " / 规格："
                        + scenario.product().spec()
                        + " / 价格："
                        + scenario.product().price().amount()
                        + "元 / 成分与配置："
                        + String.join("、", scenario.product().ingredients())
                        + " / 功效："
                        + String.join("、", scenario.product().benefits())
                        + "\n触发原因："
                        + selected.winner().triggerReason()
                        + "\n生成的话术："
                        + finalScript
                        + "\n生成的动作建议："
                        + actionAdvice;

        Set<String> judgeCandidates = new LinkedHashSet<>();
        judgeCandidates.add(judgeModel);
        judgeCandidates.add("nvidia/nemotron-3-ultra-550b-a55b:free");
        judgeCandidates.add("recursive/flint-v1.1:free");
        judgeCandidates.add("openrouter/free");

        RuntimeException lastError = null;
        for (String model : judgeCandidates) {
            try {
                Map<String, Object> body =
                        Map.of(
                                "model",
                                model,
                                "temperature",
                                0.0,
                                "max_tokens",
                                1024,
                                "messages",
                                List.of(
                                        Map.of("role", "system", "content", JUDGE_SYSTEM_PROMPT),
                                        Map.of("role", "user", "content", userContent)));
                String raw =
                        client.post()
                                .uri("/chat/completions")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                                .header("HTTP-Referer", "https://github.com/nhh37740-glitch")
                                .header("X-Title", "live-teleprompter-agent-eval")
                                .contentType(MediaType.APPLICATION_JSON)
                                .body(body)
                                .retrieve()
                                .body(String.class);
                JsonNode root = objectMapper.readTree(raw);
                String content =
                        root.path("choices").path(0).path("message").path("content").asText("");
                String json = extractJson(content);
                JsonNode parsed = objectMapper.readTree(json);
                int relevance = parsed.path("relevance").asInt(-1);
                int grounding = parsed.path("grounding").asInt(-1);
                int naturalness = parsed.path("naturalness").asInt(-1);
                String rationale = parsed.path("rationale").asText("").trim();
                if (relevance < 1 || grounding < 1 || naturalness < 1) {
                    throw new IllegalStateException("Invalid judge scores: " + content);
                }
                return new JudgeVerdict(model, relevance, grounding, naturalness, rationale);
            } catch (Exception ex) {
                lastError = new IllegalStateException("Judge model " + model + " failed", ex);
            }
        }
        throw new IllegalStateException("All judge models failed", lastError);
    }

    private static void writeMarkdownReport(
            String primaryModel, String judgeModel, List<EvalOutcome> outcomes) throws IOException {
        Files.createDirectories(REPORT_PATH.getParent());
        StringBuilder md = new StringBuilder();
        md.append("# OpenRouter LLM-as-a-Judge 语义评测报告\n\n");
        md.append("- 生成时间（UTC）：`").append(Instant.now()).append("`\n");
        md.append("- 生成模型（首选）：`").append(primaryModel).append("`\n");
        md.append("- 裁判模型（首选）：`").append(judgeModel).append("`\n");
        md.append("- 达标门禁：相关性 / 防幻觉 / 口语自然度三项均 `>= 4 / 5`\n\n");
        md.append("| 场景 | 相关性 | 防幻觉 | 口语自然度 | 合规状态 | 结论 |\n");
        md.append("| --- | :---: | :---: | :---: | :---: | :---: |\n");
        for (EvalOutcome outcome : outcomes) {
            JudgeVerdict v = outcome.verdict();
            boolean pass = v.relevance() >= 4 && v.grounding() >= 4 && v.naturalness() >= 4;
            md.append("| ")
                    .append(outcome.scenario().name())
                    .append(" | ")
                    .append(v.relevance())
                    .append("/5 | ")
                    .append(v.grounding())
                    .append("/5 | ")
                    .append(v.naturalness())
                    .append("/5 | ")
                    .append(outcome.complianceStatus())
                    .append(" | ")
                    .append(pass ? "PASS" : "FAIL")
                    .append(" |\n");
        }
        md.append("\n## 模型真实输出与裁判评语\n\n");
        for (EvalOutcome outcome : outcomes) {
            md.append("### ").append(outcome.scenario().name()).append("\n\n");
            md.append("- **可用真实素材**：").append(outcome.groundedMaterial()).append("\n");
            md.append("- **最终合规话术**：").append(outcome.finalScript()).append("\n");
            md.append("- **动作建议**：").append(outcome.actionAdvice()).append("\n");
            md.append("- **合规检查**：")
                    .append(outcome.complianceStatus())
                    .append("（命中违禁词：")
                    .append(outcome.hitBannedWords())
                    .append("）\n");
            md.append("- **裁判模型**：`").append(outcome.verdict().judgeModel()).append("`\n");
            md.append("- **裁判评语**：").append(outcome.verdict().rationale()).append("\n\n");
        }
        Files.writeString(REPORT_PATH, md.toString(), StandardCharsets.UTF_8);
    }

    private static List<EvalScenario> buildScenarios() {
        Product serum =
                new Product(
                        new SkuId("12345"),
                        "控油修护精华液",
                        "30ml",
                        new Price(new BigDecimal("199.00")),
                        List.of("水杨酸", "烟酰胺", "透明质酸"),
                        List.of("控油", "修护", "保湿"));
        Product headphone =
                new Product(
                        new SkuId("20001"),
                        "主动降噪蓝牙耳机",
                        "入耳式/45dB降噪",
                        new Price(new BigDecimal("299.00")),
                        List.of("主动降噪芯片", "钛合金振膜", "蓝牙5.4"),
                        List.of("深度降噪", "通透人声", "36小时续航"));

        return List.of(
                new EvalScenario(
                        "场景1：控油修护精华液 + 油皮高频刷屏提问",
                        serum,
                        new InteractionInput(
                                List.of("油皮能用吗？", "油皮能用吗？", "油皮能用吗？"),
                                new OnlineUsers(1200),
                                new ClickTrend.Changed(Direction.UP, new Rate(0.18)),
                                new Rate(0.12)),
                        new LiveStatus(LiveStage.PRODUCT_PITCH, 120, 300, "12345")),
                new EvalScenario(
                        "场景2：价格异议负面弹幕 + 性价比回应",
                        serum,
                        new InteractionInput(
                                List.of("价格太贵了", "199有点贵", "太贵了不划算"),
                                new OnlineUsers(850),
                                new ClickTrend.Changed(Direction.DOWN, new Rate(0.12)),
                                new Rate(0.05)),
                        new LiveStatus(LiveStage.PRODUCT_PITCH, 150, 300, "12345")),
                new EvalScenario(
                        "场景3：3C主动降噪蓝牙耳机 + 降噪效果提问",
                        headphone,
                        new InteractionInput(
                                List.of("降噪效果怎么样？", "地铁降噪行吗？", "降噪强不强？"),
                                new OnlineUsers(1800),
                                new ClickTrend.Changed(Direction.UP, new Rate(0.15)),
                                new Rate(0.15)),
                        new LiveStatus(LiveStage.PRODUCT_PITCH, 120, 300, "20001")));
    }

    private static Map<String, String> loadBannedWordsFromInitSql() throws IOException {
        String sql = Files.readString(Path.of("docker/mysql/init.sql"), StandardCharsets.UTF_8);
        Map<String, String> map = new LinkedHashMap<>();
        Matcher matcher = BANNED_ROW_PATTERN.matcher(sql);
        while (matcher.find()) {
            map.putIfAbsent(matcher.group(1), matcher.group(2));
        }
        return map;
    }

    private static LiveAdvice toStageAdvice(StageAdvice advice) {
        return switch (advice) {
            case KeepCurrentStage(LiveStage currentStage, String guidance, StageScore score) ->
                    new LiveAdvice(
                            AdviceSource.STAGE_ENGINE,
                            toPriority(score.value()),
                            new PriorityScore(score.value()),
                            "STAGE_KEEP:" + currentStage.name(),
                            guidance,
                            "保持当前阶段：" + currentStage.name());
            case SwitchToNextStage(
                            LiveStage currentStage,
                            LiveStage nextStage,
                            String reason,
                            StageScore score) ->
                    new LiveAdvice(
                            AdviceSource.STAGE_ENGINE,
                            toPriority(score.value()),
                            new PriorityScore(score.value()),
                            "STAGE_SWITCH:" + nextStage.name(),
                            "从" + currentStage.name() + "切换至" + nextStage.name(),
                            reason);
        };
    }

    private static Priority toPriority(int score) {
        if (score >= 80) {
            return Priority.HIGH;
        }
        if (score >= 50) {
            return Priority.MEDIUM;
        }
        return Priority.LOW;
    }

    private static String envOrDefault(String name, String defaultValue) {
        String value = System.getenv(name);
        return (value == null || value.isBlank()) ? defaultValue : value.trim();
    }

    private static String extractJson(String raw) {
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new IllegalStateException("No JSON found in judge content: " + raw);
        }
        return raw.substring(start, end + 1);
    }

    private record EvalScenario(
            String name, Product product, InteractionInput input, LiveStatus liveStatus) {}

    private record JudgeVerdict(
            String judgeModel, int relevance, int grounding, int naturalness, String rationale) {}

    private record EvalOutcome(
            EvalScenario scenario,
            String groundedMaterial,
            String finalScript,
            String actionAdvice,
            String complianceStatus,
            List<String> hitBannedWords,
            JudgeVerdict verdict) {}
}
