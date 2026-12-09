package com.teleprompter.acceptance;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.teleprompter.pipeline.PromptOutPayload;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

final class SseTestClient implements AutoCloseable {

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final BlockingQueue<PromptOutPayload> received = new LinkedBlockingQueue<>();
    private final CountDownLatch connected = new CountDownLatch(1);
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private volatile InputStream responseStream;
    private volatile CompletableFuture<Void> readerFuture;

    SseTestClient(ObjectMapper objectMapper) {
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        this.objectMapper = objectMapper;
    }

    void connect(URI streamUri, Duration connectTimeout) throws InterruptedException {
        HttpRequest request =
                HttpRequest.newBuilder(streamUri)
                        .header("Accept", "text/event-stream")
                        .GET()
                        .build();
        this.readerFuture =
                httpClient
                        .sendAsync(request, HttpResponse.BodyHandlers.ofInputStream())
                        .thenAccept(this::readStream)
                        .exceptionally(ex -> null);
        if (!connected.await(connectTimeout.toMillis(), TimeUnit.MILLISECONDS)) {
            throw new IllegalStateException("Timed out waiting for SSE connection: " + streamUri);
        }
    }

    PromptOutPayload poll(Duration timeout) throws InterruptedException {
        return received.poll(timeout.toMillis(), TimeUnit.MILLISECONDS);
    }

    @Override
    public void close() {
        closed.set(true);
        InputStream stream = this.responseStream;
        if (stream != null) {
            try {
                stream.close();
            } catch (IOException ignored) {
                // Best-effort cleanup during test teardown.
            }
        }
        CompletableFuture<Void> future = this.readerFuture;
        if (future != null) {
            future.cancel(true);
        }
        httpClient.shutdownNow();
    }

    private void readStream(HttpResponse<InputStream> response) {
        if (response.statusCode() != 200) {
            return;
        }
        this.responseStream = response.body();
        connected.countDown();
        try (BufferedReader reader =
                new BufferedReader(
                        new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
            String line;
            while (!closed.get() && (line = reader.readLine()) != null) {
                if (line.startsWith("data:")) {
                    String json = line.substring("data:".length()).trim();
                    if (!json.isEmpty()) {
                        received.offer(objectMapper.readValue(json, PromptOutPayload.class));
                    }
                }
            }
        } catch (IOException ignored) {
            // Expected when test closes the SSE connection.
        }
    }
}
