package com.teleprompter.promptgen;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "teleprompter.llm")
public class PromptGenProperties {

    private String provider = "openrouter";
    private String baseUrl = "https://openrouter.ai/api/v1";
    private String apiKey = "";
    private String model = "nvidia/nemotron-3-ultra-550b-a55b:free";
    private List<String> fallbackModels =
            List.of("recursive/flint-v1.1:free", "google/gemma-4-31b-it:free", "openrouter/free");
    private int maxTokens = 1024;
    private int timeoutSeconds = 30;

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

    public int getTimeoutSeconds() {
        return timeoutSeconds;
    }

    public void setTimeoutSeconds(int timeoutSeconds) {
        this.timeoutSeconds = timeoutSeconds;
    }

    public boolean isLiveEnabled() {
        return apiKey != null && !apiKey.isBlank();
    }
}
