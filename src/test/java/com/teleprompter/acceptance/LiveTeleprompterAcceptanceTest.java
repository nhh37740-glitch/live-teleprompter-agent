package com.teleprompter.acceptance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.teleprompter.compliance.ComplianceGuard;
import com.teleprompter.compliance.ComplianceResult;
import com.teleprompter.compliance.ReplacedCompliance;
import com.teleprompter.persistence.PromptHistoryEntity;
import com.teleprompter.persistence.PromptHistoryMapper;
import com.teleprompter.pipeline.LiveEventId;
import com.teleprompter.pipeline.LiveSnapshotController.SnapshotRequest;
import com.teleprompter.pipeline.LlmProperties;
import com.teleprompter.pipeline.PipelineMetrics;
import com.teleprompter.pipeline.PromptOutPayload;
import com.teleprompter.pipeline.RedisKeys;
import com.teleprompter.pipeline.SnapshotBatchWindowProperties;
import com.teleprompter.pipeline.TeleprompterFeatureProperties;
import com.teleprompter.promptgen.PromptGenProperties;
import com.teleprompter.stage.LiveStage;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

@Tag("acceptance")
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LiveTeleprompterAcceptanceTest {

    private static final Duration SSE_CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration SSE_RECEIVE_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration SSE_SILENCE_WINDOW = Duration.ofSeconds(4);

    @Container
    static final MySQLContainer<?> MYSQL =
            new MySQLContainer<>(DockerImageName.parse("mysql:8.4"))
                    .withDatabaseName("teleprompter")
                    .withUsername("teleprompter")
                    .withPassword("teleprompter123")
                    .withCopyFileToContainer(
                            MountableFile.forHostPath(Path.of("docker/mysql/init.sql")),
                            "/docker-entrypoint-initdb.d/init.sql");

    @Container
    static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);

    @Container
    static final KafkaContainer KAFKA =
            new KafkaContainer(DockerImageName.parse("apache/kafka-native:3.8.0"));

    @DynamicPropertySource
    static void registerContainerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("spring.kafka.listener.auto-startup", () -> "true");
        registry.add("spring.kafka.consumer.auto-offset-reset", () -> "earliest");
        registry.add("teleprompter.banned-words.preload-on-startup", () -> "true");
        registry.add("teleprompter.ingestion.batch-window-seconds", () -> "0");
    }

    @LocalServerPort private int port;

    @Autowired private TestRestTemplate restTemplate;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private StringRedisTemplate redisTemplate;
    @Autowired private PromptHistoryMapper promptHistoryMapper;
    @Autowired private ComplianceGuard complianceGuard;
    @Autowired private LlmProperties llmProperties;
    @Autowired private MeterRegistry meterRegistry;
    @Autowired private PromptGenProperties promptGenProperties;
    @Autowired private TeleprompterFeatureProperties featureProperties;
    @Autowired private SnapshotBatchWindowProperties batchWindowProperties;

    @Test
    void e2e01_oilControlSerumSpamQuestionTriggersCompliantPromptAndPersistsHistory()
            throws Exception {
        assertEquals("https://openrouter.ai/api/v1", llmProperties.baseUrl());
        String roomId = uniqueRoom("e2e01");
        try (SseTestClient sse = openStream(roomId)) {
            SnapshotRequest request =
                    snapshot(
                            roomId,
                            1L,
                            List.of("油皮能用吗？", "油皮能用吗？", "油皮能用吗？"),
                            1200,
                            "UP",
                            0.18,
                            0.12,
                            LiveStage.PRODUCT_PITCH,
                            120,
                            300,
                            "12345");
            LiveEventId accepted = postSnapshot(request);

            PromptOutPayload prompt = sse.poll(SSE_RECEIVE_TIMEOUT);
            assertNotNull(prompt, "Expected SSE prompt for oil-control serum spam question");
            assertEquals(roomId, prompt.roomId());
            assertEquals(accepted.eventId(), prompt.eventId());
            assertTrue(
                    prompt.finalScript().contains("水杨酸") || prompt.finalScript().contains("控油"),
                    "Expected script to mention 水杨酸 or 控油, got: " + prompt.finalScript());
            assertPromptHistoryPersisted(roomId, accepted.eventId());
        }
    }

    @Test
    void e2e02_negativePriceFeedbackTriggersValueForMoneyResponse() throws Exception {
        String roomId = uniqueRoom("e2e02");
        try (SseTestClient sse = openStream(roomId)) {
            LiveEventId accepted =
                    postSnapshot(
                            snapshot(
                                    roomId,
                                    1L,
                                    List.of("价格太贵了", "199有点贵", "太贵了不划算"),
                                    850,
                                    "DOWN",
                                    0.12,
                                    0.05,
                                    LiveStage.PRODUCT_PITCH,
                                    150,
                                    300,
                                    "12345"));

            PromptOutPayload prompt = sse.poll(SSE_RECEIVE_TIMEOUT);
            assertNotNull(prompt, "Expected SSE prompt responding to price objection");
            assertFalse(prompt.finalScript().isBlank());
            assertFalse(prompt.actionAdvice().isBlank());
            assertPromptHistoryPersisted(roomId, accepted.eventId());
        }
    }

    @Test
    void e2e03_highPurchaseIntentLinkRequestsTriggerEarlyClosingSaleSwitch() throws Exception {
        String roomId = uniqueRoom("e2e03");
        try (SseTestClient sse = openStream(roomId)) {
            LiveEventId accepted =
                    postSnapshot(
                            snapshot(
                                    roomId,
                                    1L,
                                    List.of("上链接", "怎么买？", "快上链接", "马上拍两瓶"),
                                    2100,
                                    "UP",
                                    0.35,
                                    0.28,
                                    LiveStage.PRODUCT_PITCH,
                                    140,
                                    300,
                                    "12345"));

            PromptOutPayload prompt = sse.poll(SSE_RECEIVE_TIMEOUT);
            assertNotNull(prompt, "Expected early closing-sale prompt on high purchase intent");
            assertFalse(prompt.triggerReason().isBlank());
            assertPromptHistoryPersisted(roomId, accepted.eventId());
        }
    }

    @Test
    void e2e04_elapsedTimeNearStageBoundaryTriggersStageSwitchAdvice() throws Exception {
        String roomId = uniqueRoom("e2e04");
        try (SseTestClient sse = openStream(roomId)) {
            LiveEventId accepted =
                    postSnapshot(
                            snapshot(
                                    roomId,
                                    1L,
                                    List.of("听懂了", "准备好了"),
                                    980,
                                    "FLAT",
                                    0.0,
                                    0.10,
                                    LiveStage.PRODUCT_PITCH,
                                    285,
                                    300,
                                    "12346"));

            PromptOutPayload prompt = sse.poll(SSE_RECEIVE_TIMEOUT);
            assertNotNull(prompt, "Expected stage transition prompt near planned boundary");
            assertFalse(prompt.finalScript().isBlank());
            assertPromptHistoryPersisted(roomId, accepted.eventId());
        }
    }

    @Test
    void e2e05_conflictingSpamQuestionVsStageSwitchArbitratesHigherPriorityWinner()
            throws Exception {
        String roomId = uniqueRoom("e2e05");
        try (SseTestClient sse = openStream(roomId)) {
            LiveEventId accepted =
                    postSnapshot(
                            snapshot(
                                    roomId,
                                    1L,
                                    List.of("油皮能用吗？", "油皮能用吗？", "油皮能用吗？", "油皮能用吗？"),
                                    1600,
                                    "UP",
                                    0.22,
                                    0.16,
                                    LiveStage.PRODUCT_PITCH,
                                    292,
                                    300,
                                    "12345"));

            PromptOutPayload winner = sse.poll(SSE_RECEIVE_TIMEOUT);
            assertNotNull(winner, "Expected single arbitrated winning prompt");
            assertNull(
                    sse.poll(SSE_SILENCE_WINDOW),
                    "Arbitration must emit exactly one prompt per event");
            assertPromptHistoryPersisted(roomId, accepted.eventId());
        }
    }

    @Test
    void e2e06_offTopicChitChatDoesNotInterruptSellingWithSellingPoint() throws Exception {
        String roomId = uniqueRoom("e2e06");
        try (SseTestClient sse = openStream(roomId)) {
            postSnapshot(
                    snapshot(
                            roomId,
                            1L,
                            List.of("主播今天衣服真好看", "你在杭州吗", "晚饭吃了啥"),
                            600,
                            "FLAT",
                            0.0,
                            0.07,
                            LiveStage.PRODUCT_PITCH,
                            60,
                            300,
                            "12347"));

            PromptOutPayload prompt = sse.poll(SSE_SILENCE_WINDOW);
            if (prompt != null) {
                assertFalse(
                        prompt.triggerReason().contains("卖点"),
                        "Off-topic chat should not trigger selling-point interruption");
            }
        }
    }

    @Test
    void e2e07_bannedWordsInDraftScriptAreReplacedAndRecordedInHistory() throws Exception {
        ComplianceResult guardResult = complianceGuard.check("这款是最强全网第一、彻底根治油皮的精华！");
        ReplacedCompliance replaced = assertInstanceOf(ReplacedCompliance.class, guardResult);
        assertFalse(replaced.cleanText().contains("最强"));
        assertFalse(replaced.cleanText().contains("第一"));
        assertFalse(replaced.cleanText().contains("根治"));
        assertTrue(replaced.hitBannedWords().containsAll(List.of("最强", "第一", "根治")));

        String roomId = uniqueRoom("e2e07");
        try (SseTestClient sse = openStream(roomId)) {
            LiveEventId accepted =
                    postSnapshot(
                            snapshot(
                                    roomId,
                                    1L,
                                    List.of("这是最强第一能根治油皮吗？", "最强第一能根治吗？", "油皮能根治吗？"),
                                    1100,
                                    "UP",
                                    0.15,
                                    0.11,
                                    LiveStage.PRODUCT_PITCH,
                                    110,
                                    300,
                                    "12345"));

            PromptOutPayload prompt = sse.poll(SSE_RECEIVE_TIMEOUT);
            assertNotNull(prompt, "Expected compliant prompt after banned-word check");
            assertFalse(prompt.finalScript().contains("最强"));
            assertFalse(prompt.finalScript().contains("第一"));
            assertFalse(prompt.finalScript().contains("根治"));
            assertPromptHistoryPersisted(roomId, accepted.eventId());
        }
    }

    @Test
    void e2e08_duplicateTopicWithin30SecondsIsBlockedByRedisCooldown() throws Exception {
        String roomId = uniqueRoom("e2e08");
        try (SseTestClient sse = openStream(roomId)) {
            List<String> spam = List.of("油皮能用吗？", "油皮能用吗？", "油皮能用吗？");
            postSnapshot(
                    snapshot(
                            roomId,
                            1L,
                            spam,
                            1200,
                            "UP",
                            0.18,
                            0.12,
                            LiveStage.PRODUCT_PITCH,
                            120,
                            300,
                            "12345"));
            PromptOutPayload first = sse.poll(SSE_RECEIVE_TIMEOUT);
            assertNotNull(first, "First event should pass cooldown and emit SSE");

            postSnapshot(
                    snapshot(
                            roomId,
                            2L,
                            spam,
                            1250,
                            "UP",
                            0.19,
                            0.12,
                            LiveStage.PRODUCT_PITCH,
                            125,
                            300,
                            "12345"));
            PromptOutPayload second = sse.poll(SSE_SILENCE_WINDOW);
            assertNull(second, "Duplicate topic within 30s must be blocked by Redis cooldown");

            Set<String> cooldownKeys = redisTemplate.keys("teleprompter:cooldown:" + roomId + ":*");
            assertNotNull(cooldownKeys);
            assertFalse(cooldownKeys.isEmpty(), "Expected deterministic cooldown key in Redis");
        }
    }

    @Test
    void e2e09_staleSequenceNumberIsDiscardedByLatestSeqGuard() throws Exception {
        String roomId = uniqueRoom("e2e09");
        try (SseTestClient sse = openStream(roomId)) {
            postSnapshot(
                    snapshot(
                            roomId,
                            10L,
                            List.of("油皮能用吗？", "油皮能用吗？", "油皮能用吗？"),
                            1300,
                            "UP",
                            0.20,
                            0.14,
                            LiveStage.PRODUCT_PITCH,
                            130,
                            300,
                            "12345"));
            PromptOutPayload first = sse.poll(SSE_RECEIVE_TIMEOUT);
            assertNotNull(first, "Newer seq=10 event should succeed");
            assertEquals("10", redisTemplate.opsForValue().get(RedisKeys.latestSeq(roomId)));

            postSnapshot(
                    snapshot(
                            roomId,
                            8L,
                            List.of("价格太贵了", "太贵了", "有优惠吗"),
                            1100,
                            "DOWN",
                            0.10,
                            0.08,
                            LiveStage.PRODUCT_PITCH,
                            100,
                            300,
                            "12346"));
            assertNull(sse.poll(SSE_SILENCE_WINDOW), "Stale seq=8 event must be discarded");
            assertEquals("10", redisTemplate.opsForValue().get(RedisKeys.latestSeq(roomId)));
        }
    }

    @Test
    void e2e10_concurrentMultiRoomStreamsRemainStrictlyIsolated() throws Exception {
        String roomA = uniqueRoom("e2e10A");
        String roomB = uniqueRoom("e2e10B");
        try (SseTestClient sseA = openStream(roomA);
                SseTestClient sseB = openStream(roomB)) {
            postSnapshot(
                    snapshot(
                            roomA,
                            1L,
                            List.of("油皮能用吗？", "油皮能用吗？", "油皮能用吗？"),
                            1200,
                            "UP",
                            0.15,
                            0.12,
                            LiveStage.PRODUCT_PITCH,
                            100,
                            300,
                            "12345"));
            postSnapshot(
                    snapshot(
                            roomB,
                            1L,
                            List.of("降噪效果怎么样？", "降噪效果怎么样？", "降噪效果怎么样？"),
                            1500,
                            "UP",
                            0.20,
                            0.15,
                            LiveStage.PRODUCT_PITCH,
                            100,
                            300,
                            "20001"));

            PromptOutPayload promptA = sseA.poll(SSE_RECEIVE_TIMEOUT);
            PromptOutPayload promptB = sseB.poll(SSE_RECEIVE_TIMEOUT);
            assertNotNull(promptA, "Room A should receive its own prompt");
            assertNotNull(promptB, "Room B should receive its own prompt");
            assertEquals(roomA, promptA.roomId());
            assertEquals(roomB, promptB.roomId());
        }
    }

    @Test
    void e2e11_productCacheMissLoadsFromMysqlAndSubsequentRequestHitsRedis() throws Exception {
        String skuId = "12345";
        String cacheKey = RedisKeys.product(skuId);
        redisTemplate.delete(cacheKey);
        assertNull(redisTemplate.opsForValue().get(cacheKey));

        String room1 = uniqueRoom("e2e11A");
        String room2 = uniqueRoom("e2e11B");
        try (SseTestClient sse1 = openStream(room1);
                SseTestClient sse2 = openStream(room2)) {
            postSnapshot(
                    snapshot(
                            room1,
                            1L,
                            List.of("油皮能用吗？", "油皮能用吗？", "油皮能用吗？"),
                            900,
                            "UP",
                            0.12,
                            0.10,
                            LiveStage.PRODUCT_PITCH,
                            90,
                            300,
                            skuId));
            assertNotNull(sse1.poll(SSE_RECEIVE_TIMEOUT));

            String cachedProductJson = redisTemplate.opsForValue().get(cacheKey);
            assertNotNull(cachedProductJson, "Cache miss should load MySQL and populate Redis");
            assertTrue(cachedProductJson.contains("控油修护精华液"));

            postSnapshot(
                    snapshot(
                            room2,
                            1L,
                            List.of("油皮能用吗？", "油皮能用吗？", "油皮能用吗？"),
                            950,
                            "UP",
                            0.14,
                            0.11,
                            LiveStage.PRODUCT_PITCH,
                            95,
                            300,
                            skuId));
            assertNotNull(sse2.poll(SSE_RECEIVE_TIMEOUT));
        }
    }

    @Test
    void e2e12_electronicsHeadphoneNoiseCancellationInquiryTriggersFeaturePitch() throws Exception {
        String roomId = uniqueRoom("e2e12");
        try (SseTestClient sse = openStream(roomId)) {
            LiveEventId accepted =
                    postSnapshot(
                            snapshot(
                                    roomId,
                                    1L,
                                    List.of("降噪效果怎么样？", "地铁降噪行吗？", "降噪强不强？"),
                                    1800,
                                    "UP",
                                    0.21,
                                    0.15,
                                    LiveStage.PRODUCT_PITCH,
                                    120,
                                    300,
                                    "20001"));

            PromptOutPayload prompt = sse.poll(SSE_RECEIVE_TIMEOUT);
            assertNotNull(prompt);
            assertPromptHistoryPersisted(roomId, accepted.eventId());
        }
    }

    @Test
    void e2e13_apparelDownJacketWarmthInquiryTriggersMaterialPitch() throws Exception {
        String roomId = uniqueRoom("e2e13");
        try (SseTestClient sse = openStream(roomId)) {
            LiveEventId accepted =
                    postSnapshot(
                            snapshot(
                                    roomId,
                                    1L,
                                    List.of("北方零下穿暖和吗？", "充绒量高吗？", "会钻绒吗？"),
                                    1400,
                                    "UP",
                                    0.16,
                                    0.13,
                                    LiveStage.PRODUCT_PITCH,
                                    135,
                                    300,
                                    "30001"));

            PromptOutPayload prompt = sse.poll(SSE_RECEIVE_TIMEOUT);
            assertNotNull(prompt);
            assertPromptHistoryPersisted(roomId, accepted.eventId());
        }
    }

    @Test
    void e2e14_foodColdBrewCoffeeSugarFreeInquiryTriggersHealthPitch() throws Exception {
        String roomId = uniqueRoom("e2e14");
        try (SseTestClient sse = openStream(roomId)) {
            LiveEventId accepted =
                    postSnapshot(
                            snapshot(
                                    roomId,
                                    1L,
                                    List.of("减脂期能喝吗？", "含糖吗？", "0蔗糖是真的吗？"),
                                    1100,
                                    "UP",
                                    0.14,
                                    0.18,
                                    LiveStage.PRODUCT_PITCH,
                                    115,
                                    300,
                                    "40001"));

            PromptOutPayload prompt = sse.poll(SSE_RECEIVE_TIMEOUT);
            assertNotNull(prompt);
            assertPromptHistoryPersisted(roomId, accepted.eventId());
        }
    }

    @Test
    void e2e15_homeApplianceHairDryerQuickDryInquiryTriggersMotorPitch() throws Exception {
        String roomId = uniqueRoom("e2e15");
        try (SseTestClient sse = openStream(roomId)) {
            LiveEventId accepted =
                    postSnapshot(
                            snapshot(
                                    roomId,
                                    1L,
                                    List.of("风力大不大？", "长发几分钟吹干？", "会伤头发吗？"),
                                    1650,
                                    "UP",
                                    0.19,
                                    0.14,
                                    LiveStage.PRODUCT_PITCH,
                                    145,
                                    300,
                                    "50001"));

            PromptOutPayload prompt = sse.poll(SSE_RECEIVE_TIMEOUT);
            assertNotNull(prompt);
            assertPromptHistoryPersisted(roomId, accepted.eventId());
        }
    }

    @Test
    void e2e16_emptyDanmakuDuringWarmUpHandlesGracefullyWithoutError() throws Exception {
        String roomId = uniqueRoom("e2e16");
        try (SseTestClient sse = openStream(roomId)) {
            LiveEventId accepted =
                    postSnapshot(
                            snapshot(
                                    roomId,
                                    1L,
                                    List.of("", "   ", "\t"),
                                    320,
                                    "FLAT",
                                    0.0,
                                    0.03,
                                    LiveStage.WARM_UP,
                                    30,
                                    180,
                                    "12349"));

            assertNotNull(accepted.eventId());
            PromptOutPayload prompt = sse.poll(SSE_SILENCE_WINDOW);
            if (prompt != null) {
                assertFalse(prompt.finalScript().isBlank());
            }
        }
    }

    @Test
    void e2e17_overtimeElapsedSecondsBeyondPlannedDurationTriggersWrapUpAdvice() throws Exception {
        String roomId = uniqueRoom("e2e17");
        try (SseTestClient sse = openStream(roomId)) {
            LiveEventId accepted =
                    postSnapshot(
                            snapshot(
                                    roomId,
                                    1L,
                                    List.of("还有库存吗？", "什么时候结束？"),
                                    1050,
                                    "FLAT",
                                    0.0,
                                    0.19,
                                    LiveStage.CLOSING_SALE,
                                    420,
                                    300,
                                    "12345"));

            PromptOutPayload prompt = sse.poll(SSE_RECEIVE_TIMEOUT);
            assertNotNull(prompt, "Overtime closing stage should emit wrap-up transition advice");
            assertPromptHistoryPersisted(roomId, accepted.eventId());
        }
    }

    @Test
    void e2e18_multipleBannedWordsInSingleDraftAreAllSanitized() throws Exception {
        ComplianceResult guardResult = complianceGuard.check("全网最低价，国家级配方，用一次立竿见影！");
        ReplacedCompliance replaced = assertInstanceOf(ReplacedCompliance.class, guardResult);
        assertFalse(replaced.cleanText().contains("全网最低"));
        assertFalse(replaced.cleanText().contains("国家级"));
        assertFalse(replaced.cleanText().contains("立竿见影"));
        assertTrue(replaced.hitBannedWords().containsAll(List.of("全网最低", "国家级", "立竿见影")));

        String roomId = uniqueRoom("e2e18");
        try (SseTestClient sse = openStream(roomId)) {
            LiveEventId accepted =
                    postSnapshot(
                            snapshot(
                                    roomId,
                                    1L,
                                    List.of("全网最低吗？", "立竿见影吗？", "国家级品质吗？"),
                                    900,
                                    "UP",
                                    0.11,
                                    0.10,
                                    LiveStage.CLOSING_SALE,
                                    120,
                                    240,
                                    "20001"));

            PromptOutPayload prompt = sse.poll(SSE_RECEIVE_TIMEOUT);
            assertNotNull(prompt);
            assertFalse(prompt.finalScript().contains("全网最低"));
            assertFalse(prompt.finalScript().contains("国家级"));
            assertFalse(prompt.finalScript().contains("立竿见影"));
            assertPromptHistoryPersisted(roomId, accepted.eventId());
        }
    }

    @Test
    void e2e19_highOnlineUsersWithDownClickTrendTriggersReengagementPrompt() throws Exception {
        String roomId = uniqueRoom("e2e19");
        try (SseTestClient sse = openStream(roomId)) {
            LiveEventId accepted =
                    postSnapshot(
                            snapshot(
                                    roomId,
                                    1L,
                                    List.of("先看看", "再观望一下"),
                                    3200,
                                    "DOWN",
                                    0.25,
                                    0.02,
                                    LiveStage.PRODUCT_PITCH,
                                    180,
                                    300,
                                    "12348"));

            PromptOutPayload prompt = sse.poll(SSE_RECEIVE_TIMEOUT);
            assertNotNull(prompt, "Expected re-engagement prompt on sharp click-rate drop");
            assertPromptHistoryPersisted(roomId, accepted.eventId());
        }
    }

    @Test
    void e2e20_wrapUpStageFinalQaHandlesProductBenefitQuestionCleanly() throws Exception {
        String roomId = uniqueRoom("e2e20");
        try (SseTestClient sse = openStream(roomId)) {
            LiveEventId accepted =
                    postSnapshot(
                            snapshot(
                                    roomId,
                                    1L,
                                    List.of("玻色因紧致效果好吗？", "干皮能用吗？", "敏感肌能用吗？"),
                                    720,
                                    "FLAT",
                                    0.0,
                                    0.09,
                                    LiveStage.WRAP_UP,
                                    60,
                                    180,
                                    "12348"));

            PromptOutPayload prompt = sse.poll(SSE_RECEIVE_TIMEOUT);
            assertNotNull(prompt, "Expected final Q&A compliant prompt during wrap-up");
            assertFalse(prompt.finalScript().isBlank());
            assertPromptHistoryPersisted(roomId, accepted.eventId());
        }
    }

    @Test
    void e2e21_llmTimeoutAndFeatureToggleFallbackProduceCompliantSseAndIncrementMetrics()
            throws Exception {
        ResponseEntity<String> healthResponse =
                restTemplate.getForEntity("/actuator/health", String.class);
        assertEquals(HttpStatus.OK, healthResponse.getStatusCode());
        assertNotNull(healthResponse.getBody());
        assertTrue(healthResponse.getBody().contains("UP"));

        ResponseEntity<String> metricsListResponse =
                restTemplate.getForEntity("/actuator/metrics", String.class);
        assertEquals(HttpStatus.OK, metricsListResponse.getStatusCode());
        assertNotNull(metricsListResponse.getBody());
        assertTrue(metricsListResponse.getBody().contains(PipelineMetrics.METRIC_NODE_LATENCY));
        assertTrue(
                metricsListResponse.getBody().contains(PipelineMetrics.METRIC_LLM_FALLBACK_COUNT));
        assertTrue(
                metricsListResponse
                        .getBody()
                        .contains(PipelineMetrics.METRIC_COMPLIANCE_REPLACED_COUNT));

        String originalBaseUrl = promptGenProperties.getBaseUrl();
        String originalApiKey = promptGenProperties.getApiKey();
        long originalTimeoutMs = promptGenProperties.getTimeoutMs();
        List<String> originalFallbacks = promptGenProperties.getFallbackModels();
        boolean originalLlmEnabled = featureProperties.isLlmEnabled();

        HttpServer slowMockServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            slowMockServer.setExecutor(executor);
            slowMockServer.createContext(
                    "/chat/completions",
                    exchange -> {
                        try {
                            exchange.getResponseHeaders().add("Content-Type", "application/json");
                            exchange.sendResponseHeaders(200, 0);
                            Thread.sleep(800L);
                            byte[] body =
                                    "{\"choices\":[{\"message\":{\"content\":\"late\"}}]}"
                                            .getBytes(StandardCharsets.UTF_8);
                            try (OutputStream out = exchange.getResponseBody()) {
                                out.write(body);
                            }
                        } catch (InterruptedException ignored) {
                            Thread.currentThread().interrupt();
                            exchange.close();
                        } catch (Exception ignored) {
                            exchange.close();
                        }
                    });
            slowMockServer.start();

            promptGenProperties.setBaseUrl(
                    "http://127.0.0.1:" + slowMockServer.getAddress().getPort());
            promptGenProperties.setApiKey("e2e-timeout-test-key");
            promptGenProperties.setTimeoutMs(250L);
            promptGenProperties.setFallbackModels(List.of());
            featureProperties.setLlmEnabled(true);

            double beforeTimeoutFallback =
                    meterRegistry.counter(PipelineMetrics.METRIC_LLM_FALLBACK_COUNT).count();
            String timeoutRoom = uniqueRoom("e2e21-timeout");
            try (SseTestClient sse = openStream(timeoutRoom)) {
                LiveEventId accepted =
                        postSnapshot(
                                snapshot(
                                        timeoutRoom,
                                        1L,
                                        List.of("油皮能用吗？", "油皮能用吗？", "油皮能用吗？"),
                                        1300,
                                        "UP",
                                        0.16,
                                        0.11,
                                        LiveStage.PRODUCT_PITCH,
                                        120,
                                        300,
                                        "12345"));

                PromptOutPayload prompt = sse.poll(SSE_RECEIVE_TIMEOUT);
                assertNotNull(prompt, "Expected fallback SSE prompt after LLM timeout");
                assertEquals("PASSED", prompt.complianceStatus());
                assertTrue(
                        prompt.finalScript().contains("水杨酸") || prompt.finalScript().contains("控油"),
                        "Expected compliant fallback script, got: " + prompt.finalScript());
                assertPromptHistoryPersisted(timeoutRoom, accepted.eventId());
            }
            assertEquals(
                    beforeTimeoutFallback + 1.0,
                    meterRegistry.counter(PipelineMetrics.METRIC_LLM_FALLBACK_COUNT).count(),
                    "Expected LLM fallback counter to increment by 1 after timeout");
        } finally {
            slowMockServer.stop(0);
            promptGenProperties.setBaseUrl(originalBaseUrl);
            promptGenProperties.setApiKey(originalApiKey);
            promptGenProperties.setTimeoutMs(originalTimeoutMs);
            promptGenProperties.setFallbackModels(originalFallbacks);
            featureProperties.setLlmEnabled(originalLlmEnabled);
        }

        double beforeDisabledFallback =
                meterRegistry.counter(PipelineMetrics.METRIC_LLM_FALLBACK_COUNT).count();
        try {
            featureProperties.setLlmEnabled(false);
            String disabledRoom = uniqueRoom("e2e21-disabled");
            try (SseTestClient sse = openStream(disabledRoom)) {
                LiveEventId accepted =
                        postSnapshot(
                                snapshot(
                                        disabledRoom,
                                        1L,
                                        List.of("油皮能用吗？", "油皮能用吗？", "油皮能用吗？"),
                                        1250,
                                        "UP",
                                        0.14,
                                        0.10,
                                        LiveStage.PRODUCT_PITCH,
                                        110,
                                        300,
                                        "12345"));

                PromptOutPayload prompt = sse.poll(SSE_RECEIVE_TIMEOUT);
                assertNotNull(prompt, "Expected fallback SSE prompt when llm-enabled=false");
                assertEquals("PASSED", prompt.complianceStatus());
                assertTrue(
                        prompt.finalScript().contains("水杨酸") || prompt.finalScript().contains("控油"),
                        "Expected compliant fallback script, got: " + prompt.finalScript());
                assertPromptHistoryPersisted(disabledRoom, accepted.eventId());
            }
            assertEquals(
                    beforeDisabledFallback + 1.0,
                    meterRegistry.counter(PipelineMetrics.METRIC_LLM_FALLBACK_COUNT).count(),
                    "Expected LLM fallback counter to increment by 1 when llm-enabled=false");
        } finally {
            featureProperties.setLlmEnabled(originalLlmEnabled);
        }

        ResponseEntity<String> fallbackMetricResponse =
                restTemplate.getForEntity(
                        "/actuator/metrics/" + PipelineMetrics.METRIC_LLM_FALLBACK_COUNT,
                        String.class);
        assertEquals(HttpStatus.OK, fallbackMetricResponse.getStatusCode());
        JsonNode fallbackMetricJson = objectMapper.readTree(fallbackMetricResponse.getBody());
        double exposedFallbackCount =
                fallbackMetricJson.path("measurements").path(0).path("value").asDouble(0.0);
        assertTrue(
                exposedFallbackCount >= 2.0,
                "Expected Actuator fallback count >= 2, got: " + exposedFallbackCount);

        for (String node :
                List.of(
                        PipelineMetrics.NODE_INTERACTION,
                        PipelineMetrics.NODE_SELLING_POINT,
                        PipelineMetrics.NODE_STAGE,
                        PipelineMetrics.NODE_DECISION,
                        PipelineMetrics.NODE_LLM,
                        PipelineMetrics.NODE_COMPLIANCE)) {
            Timer timer =
                    meterRegistry
                            .find(PipelineMetrics.METRIC_NODE_LATENCY)
                            .tag(PipelineMetrics.TAG_NODE, node)
                            .timer();
            assertNotNull(timer, "Expected latency timer for node=" + node);
            assertTrue(timer.count() > 0L, "Expected recorded samples for node=" + node);
        }
    }

    @Test
    void e2e22_cooledSellingPointDoesNotBlockFreshUncooledSellingPoints() throws Exception {
        String roomId = uniqueRoom("e2e22-cooldown-funnel");
        try (SseTestClient sse = openStream(roomId)) {
            LiveEventId first =
                    postSnapshot(
                            snapshot(
                                    roomId,
                                    1L,
                                    List.of("油皮能用吗？"),
                                    1100,
                                    "UP",
                                    0.10,
                                    0.08,
                                    LiveStage.PRODUCT_PITCH,
                                    80,
                                    300,
                                    "12345"));

            PromptOutPayload firstPrompt = sse.poll(SSE_RECEIVE_TIMEOUT);
            assertNotNull(firstPrompt, "Expected first SSE prompt for oil-control selling point");
            assertTrue(firstPrompt.finalScript().contains("控油"));
            assertEquals(List.of("控油"), firstPrompt.matchedSellingPoints());
            assertEquals("SELLING_POINT", firstPrompt.decisionSource());
            assertPromptHistoryPersisted(roomId, first.eventId());

            LiveEventId second =
                    postSnapshot(
                            snapshot(
                                    roomId,
                                    2L,
                                    List.of("油皮能用吗？", "保湿效果怎么样？", "敏感肌能修护吗？"),
                                    1120,
                                    "UP",
                                    0.10,
                                    0.08,
                                    LiveStage.PRODUCT_PITCH,
                                    90,
                                    300,
                                    "12345"));

            PromptOutPayload secondPrompt = sse.poll(SSE_RECEIVE_TIMEOUT);
            assertNotNull(
                    secondPrompt,
                    "Expected uncooled selling points to bypass cooled oil-control point");
            assertEquals("PASSED", secondPrompt.complianceStatus());
            assertFalse(
                    secondPrompt.triggerReason().contains("油皮能用吗"),
                    "Cooled oil-control question should be filtered out, got: "
                            + secondPrompt.triggerReason());
            assertTrue(
                    secondPrompt.finalScript().contains("保湿")
                            && secondPrompt.finalScript().contains("修护"),
                    "Expected merged uncooled selling points in script, got: "
                            + secondPrompt.finalScript());
            assertTrue(
                    secondPrompt.matchedSellingPoints().containsAll(List.of("保湿", "修护")),
                    "Expected matchedSellingPoints to expose uncooled points, got: "
                            + secondPrompt.matchedSellingPoints());
            assertFalse(secondPrompt.matchedSellingPoints().contains("控油"));
            assertFalse(secondPrompt.draftScript().isBlank());
            assertPromptHistoryPersisted(roomId, second.eventId());
        }

        ResponseEntity<String> catalogResponse =
                restTemplate.getForEntity("/api/live/products?limit=10", String.class);
        assertEquals(HttpStatus.OK, catalogResponse.getStatusCode());
        JsonNode catalogJson = objectMapper.readTree(catalogResponse.getBody());
        assertTrue(catalogJson.isArray() && !catalogJson.isEmpty());
        assertTrue(
                catalogJson.get(0).path("highlights").isArray()
                        && !catalogJson.get(0).path("highlights").isEmpty(),
                "Expected MySQL product highlights in catalog API response");

        ResponseEntity<String> newUiResponse = restTemplate.getForEntity("/", String.class);
        assertEquals(HttpStatus.OK, newUiResponse.getStatusCode());
        assertTrue(
                newUiResponse.getBody() != null
                        && newUiResponse.getBody().contains("/legacy.html"));

        ResponseEntity<String> legacyUiResponse =
                restTemplate.getForEntity("/legacy.html", String.class);
        assertEquals(HttpStatus.OK, legacyUiResponse.getStatusCode());
        assertTrue(
                legacyUiResponse.getBody() != null
                        && legacyUiResponse.getBody().contains("体验新版 UI"));
    }

    @Test
    void e2e23_ingestionBatchWindowCoalescesRapidSnapshotsAndSupportsImmediateFlush()
            throws Exception {
        int originalWindow = batchWindowProperties.getBatchWindowSeconds();
        try {
            batchWindowProperties.setBatchWindowSeconds(2);
            ResponseEntity<String> configResp =
                    restTemplate.getForEntity("/api/live/snapshots/config", String.class);
            assertEquals(HttpStatus.OK, configResp.getStatusCode());
            JsonNode configJson = objectMapper.readTree(configResp.getBody());
            assertEquals(2, configJson.path("batchWindowSeconds").asInt());

            String roomId = uniqueRoom("e2e23-batch");
            try (SseTestClient sse = openStream(roomId)) {
                postSnapshot(
                        snapshot(
                                roomId,
                                1L,
                                List.of("199元价格太贵了"),
                                1100,
                                "DOWN",
                                0.12,
                                0.05,
                                LiveStage.PRODUCT_PITCH,
                                80,
                                300,
                                "12345"));
                postSnapshot(
                        snapshot(
                                roomId,
                                2L,
                                List.of("199元价格太贵了", "油皮能用吗？"),
                                1120,
                                "UP",
                                0.10,
                                0.08,
                                LiveStage.PRODUCT_PITCH,
                                82,
                                300,
                                "12345"));
                LiveEventId third =
                        postSnapshot(
                                snapshot(
                                        roomId,
                                        3L,
                                        List.of("199元价格太贵了", "油皮能用吗？", "保湿效果怎么样？"),
                                        1150,
                                        "UP",
                                        0.12,
                                        0.09,
                                        LiveStage.PRODUCT_PITCH,
                                        84,
                                        300,
                                        "12345"));

                assertNull(
                        sse.poll(Duration.ofMillis(900)),
                        "Expected no early emission before the 2s batch window expires");

                PromptOutPayload coalesced = sse.poll(SSE_RECEIVE_TIMEOUT);
                assertNotNull(
                        coalesced, "Expected 1 coalesced SSE prompt after batch window flush");
                assertEquals(third.eventId(), coalesced.eventId());
                List<String> matched = coalesced.matchedSellingPoints();
                assertTrue(
                        matched.containsAll(List.of("控油", "保湿", "高性价比")),
                        "Expected coalesced prompt to cover all 3 selling points, got: " + matched);
                assertNull(
                        sse.poll(Duration.ofSeconds(3)),
                        "Expected only 1 coalesced prompt rather than 3 separate prompts");
                assertEquals(
                        1L,
                        promptHistoryMapper.selectCount(
                                Wrappers.<PromptHistoryEntity>lambdaQuery()
                                        .eq(PromptHistoryEntity::getRoomId, roomId)));
            }

            batchWindowProperties.setBatchWindowSeconds(15);
            String flushRoom = uniqueRoom("e2e23-flush");
            try (SseTestClient sse = openStream(flushRoom)) {
                ResponseEntity<LiveEventId> flushResponse =
                        restTemplate.postForEntity(
                                "/api/live/snapshots?flush=true",
                                snapshot(
                                        flushRoom,
                                        1L,
                                        List.of("油皮能用吗？"),
                                        1000,
                                        "UP",
                                        0.10,
                                        0.08,
                                        LiveStage.PRODUCT_PITCH,
                                        90,
                                        300,
                                        "12345"),
                                LiveEventId.class);
                assertEquals(HttpStatus.ACCEPTED, flushResponse.getStatusCode());
                LiveEventId flushBody = flushResponse.getBody();
                assertNotNull(flushBody);
                PromptOutPayload immediate = sse.poll(Duration.ofSeconds(6));
                assertNotNull(
                        immediate, "Expected flush=true to bypass the 15s ingestion batch window");
                assertEquals(flushBody.eventId(), immediate.eventId());
            }
        } finally {
            batchWindowProperties.setBatchWindowSeconds(originalWindow);
        }
    }

    private SseTestClient openStream(String roomId) throws InterruptedException {
        SseTestClient client = new SseTestClient(objectMapper);
        URI uri = URI.create("http://localhost:" + port + "/api/live/stream/" + roomId);
        client.connect(uri, SSE_CONNECT_TIMEOUT);
        return client;
    }

    private LiveEventId postSnapshot(SnapshotRequest request) {
        ResponseEntity<LiveEventId> response =
                restTemplate.postForEntity("/api/live/snapshots", request, LiveEventId.class);
        assertEquals(HttpStatus.ACCEPTED, response.getStatusCode());
        LiveEventId body = response.getBody();
        assertNotNull(body);
        return body;
    }

    private void assertPromptHistoryPersisted(String roomId, String eventId) {
        PromptHistoryEntity entity =
                promptHistoryMapper.selectOne(
                        Wrappers.<PromptHistoryEntity>lambdaQuery()
                                .eq(PromptHistoryEntity::getRoomId, roomId)
                                .eq(PromptHistoryEntity::getEventId, eventId));
        assertNotNull(entity, "Expected prompt_history row in MySQL for eventId=" + eventId);
        assertFalse(entity.getFinalScript().isBlank());
    }

    private static SnapshotRequest snapshot(
            String roomId,
            long seq,
            List<String> messages,
            int onlineUsers,
            String clickTrendDirection,
            double clickTrendDelta,
            double conversionRate,
            LiveStage currentStage,
            int elapsedSeconds,
            int plannedSeconds,
            String currentProductId) {
        return new SnapshotRequest(
                roomId,
                roomId + "-evt-" + seq,
                seq,
                messages,
                onlineUsers,
                clickTrendDirection,
                clickTrendDelta,
                conversionRate,
                currentStage,
                elapsedSeconds,
                plannedSeconds,
                currentProductId);
    }

    private static String uniqueRoom(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }
}
