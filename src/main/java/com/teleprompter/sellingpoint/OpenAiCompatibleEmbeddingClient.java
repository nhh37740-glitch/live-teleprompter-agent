package com.teleprompter.sellingpoint;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;

@Service
@EnableConfigurationProperties(SellingPointEmbeddingProperties.class)
public class OpenAiCompatibleEmbeddingClient implements TextEmbeddingClient {

    private final SellingPointEmbeddingProperties properties;
    private final ObjectMapper objectMapper;
    private final EmbeddingCache embeddingCache;
    private final HttpClient httpClient;

    public OpenAiCompatibleEmbeddingClient(
            SellingPointEmbeddingProperties properties,
            ObjectMapper objectMapper,
            ObjectProvider<EmbeddingCache> embeddingCacheProvider) {
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.embeddingCache =
                embeddingCacheProvider == null ? null : embeddingCacheProvider.getIfAvailable();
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
    public boolean isReady() {
        return properties.isLiveEnabled();
    }

    @Override
    public List<double[]> embed(List<String> texts) {
        Objects.requireNonNull(texts, "texts must not be null");
        if (texts.isEmpty()) {
            return List.of();
        }
        if (!isReady()) {
            throw new IllegalStateException("Embedding client is not enabled or configured");
        }

        Map<String, double[]> resolved = new HashMap<>();
        List<String> missingTexts = new ArrayList<>();
        Map<String, String> cacheKeys = new HashMap<>();

        for (String text : texts) {
            if (text == null || text.isBlank()) {
                throw new IllegalArgumentException("Embedding input text must not be blank");
            }
            if (resolved.containsKey(text) || cacheKeys.containsKey(text)) {
                continue;
            }
            String key = buildCacheKey(text);
            cacheKeys.put(text, key);
            Optional<double[]> cached =
                    embeddingCache == null ? Optional.empty() : embeddingCache.get(key);
            if (cached.isPresent() && cached.get().length > 0) {
                resolved.put(text, cached.get());
            } else {
                missingTexts.add(text);
            }
        }

        if (!missingTexts.isEmpty()) {
            long budgetMs = Math.max(100L, properties.getTimeoutMs());
            long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(budgetMs);
            int batchSize = Math.max(1, properties.getMaxBatchSize());
            for (int start = 0; start < missingTexts.size(); start += batchSize) {
                long remainingMs =
                        TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime());
                if (remainingMs <= 0L) {
                    throw new IllegalStateException(
                            "Embedding request timeout budget exceeded (" + budgetMs + "ms)");
                }
                int end = Math.min(start + batchSize, missingTexts.size());
                List<String> chunk = missingTexts.subList(start, end);
                List<double[]> vectors = fetchBatch(chunk, remainingMs);
                for (int i = 0; i < chunk.size(); i++) {
                    String text = chunk.get(i);
                    double[] vector = vectors.get(i);
                    resolved.put(text, vector);
                    if (embeddingCache != null) {
                        embeddingCache.put(cacheKeys.get(text), vector);
                    }
                }
            }
        }

        List<double[]> result = new ArrayList<>(texts.size());
        for (String text : texts) {
            double[] vector = resolved.get(text);
            if (vector == null || vector.length == 0) {
                throw new IllegalStateException("Missing embedding vector for text");
            }
            result.add(vector);
        }
        return result;
    }

    private List<double[]> fetchBatch(List<String> chunk, long timeoutMs) {
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", properties.getModel());
            body.put("input", chunk);
            if (properties.getDimensions() > 0) {
                body.put("dimensions", properties.getDimensions());
            }
            String requestJson = objectMapper.writeValueAsString(body);
            URI endpoint = URI.create(trimTrailingSlash(properties.getBaseUrl()) + "/embeddings");
            long effectiveTimeoutMs = Math.max(100L, timeoutMs);
            HttpRequest request =
                    HttpRequest.newBuilder(endpoint)
                            .timeout(Duration.ofMillis(effectiveTimeoutMs))
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.getApiKey())
                            .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                            .POST(
                                    HttpRequest.BodyPublishers.ofString(
                                            requestJson, StandardCharsets.UTF_8))
                            .build();

            HttpResponse<String> response = sendWithDeadline(request, effectiveTimeoutMs);
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException(
                        "Embedding API returned HTTP " + response.statusCode());
            }
            return parseVectors(response.body(), chunk.size());
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Embedding API call failed", ex);
        }
    }

    private HttpResponse<String> sendWithDeadline(HttpRequest request, long timeoutMs)
            throws Exception {
        CompletableFuture<HttpResponse<String>> future =
                httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        try {
            return future.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException ex) {
            future.cancel(true);
            throw new IllegalStateException(
                    "Embedding request timed out after " + timeoutMs + "ms", ex);
        } catch (InterruptedException ex) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw ex;
        } catch (ExecutionException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof Exception causeException) {
                throw causeException;
            }
            throw new IllegalStateException("Embedding request failed", cause);
        }
    }

    private List<double[]> parseVectors(String responseBody, int expectedCount) throws Exception {
        JsonNode root = objectMapper.readTree(responseBody);
        JsonNode data = root.path("data");
        if (!data.isArray() || data.size() < expectedCount) {
            throw new IllegalStateException(
                    "Embedding API returned unexpected data size: " + data.size());
        }
        List<IndexedVector> indexed = new ArrayList<>(data.size());
        for (int i = 0; i < data.size(); i++) {
            JsonNode item = data.get(i);
            int index = item.path("index").asInt(i);
            JsonNode embNode = item.path("embedding");
            if (!embNode.isArray() || embNode.isEmpty()) {
                throw new IllegalStateException("Embedding vector missing at index " + index);
            }
            double[] vec = new double[embNode.size()];
            for (int j = 0; j < embNode.size(); j++) {
                vec[j] = embNode.get(j).asDouble();
            }
            indexed.add(new IndexedVector(index, vec));
        }
        indexed.sort(Comparator.comparingInt(IndexedVector::index));
        List<double[]> vectors = new ArrayList<>(expectedCount);
        for (int i = 0; i < expectedCount; i++) {
            vectors.add(indexed.get(i).vector());
        }
        return vectors;
    }

    private String buildCacheKey(String text) {
        return properties.getModel()
                + ":"
                + properties.getDimensions()
                + ":"
                + sha256Hex(text.trim());
    }

    private static String sha256Hex(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }

    private static String trimTrailingSlash(String url) {
        String trimmed = url.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    private record IndexedVector(int index, double[] vector) {}
}
