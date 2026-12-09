package com.teleprompter.promptgen;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "teleprompter.llm")
public class PromptGenProperties {

    private String provider = "openrouter";
    private String baseUrl = "https://openrouter.ai/api/v1";
    private String apiKey = "";
    private String model = "nvidia/nemotron-3.5-super-vl:free";
    private List<String> fallbackModels =
            List.of(
                    "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free",
                    "nvidia/nemotron-3-ultra-550b-a55b:free",
                    "openrouter/free");
    private int maxTokens = 512;
    private long timeoutMs = 2500L;
    private boolean reasoningEnabled = false;

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey == null ? "" : apiKey;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public List<String> getFallbackModels() {
        return List.copyOf(fallbackModels);
    }

    public void setFallbackModels(List<String> fallbackModels) {
        this.fallbackModels = fallbackModels == null ? List.of() : List.copyOf(fallbackModels);
    }

    public int getMaxTokens() {
        return maxTokens;
    }

    public void setMaxTokens(int maxTokens) {
        this.maxTokens = maxTokens;
    }

    public long getTimeoutMs() {
        return timeoutMs;
    }

    public void setTimeoutMs(long timeoutMs) {
        this.timeoutMs = Math.max(100L, timeoutMs);
    }

    public int getTimeoutSeconds() {
        return (int) Math.max(1L, Math.ceil(timeoutMs / 1000.0));
    }

    public void setTimeoutSeconds(int timeoutSeconds) {
        this.timeoutMs = Math.max(1L, timeoutSeconds) * 1000L;
    }

    public boolean isReasoningEnabled() {
        return reasoningEnabled;
    }

    public void setReasoningEnabled(boolean reasoningEnabled) {
        this.reasoningEnabled = reasoningEnabled;
    }

    public boolean isLiveEnabled() {
        return apiKey != null && !apiKey.isBlank();
    }
}
