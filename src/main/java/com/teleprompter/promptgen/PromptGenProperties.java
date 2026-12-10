package com.teleprompter.promptgen;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
    private double temperature = 0.7;
    private int maxTokens = 512;
    private long timeoutMs = 2500L;
    private boolean reasoningEnabled = false;
    private Map<String, String> stageGuides = defaultStageGuides();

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

    public double getTemperature() {
        return temperature;
    }

    public void setTemperature(double temperature) {
        if (Double.isNaN(temperature) || Double.isInfinite(temperature)) {
            return;
        }
        this.temperature = Math.max(0.0, Math.min(2.0, temperature));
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

    public Map<String, String> getStageGuides() {
        return Map.copyOf(stageGuides);
    }

    public void setStageGuides(Map<String, String> stageGuides) {
        if (stageGuides == null || stageGuides.isEmpty()) {
            this.stageGuides = defaultStageGuides();
            return;
        }
        Map<String, String> merged = new LinkedHashMap<>(defaultStageGuides());
        for (Map.Entry<String, String> entry : stageGuides.entrySet()) {
            if (entry.getKey() != null
                    && !entry.getKey().isBlank()
                    && entry.getValue() != null
                    && !entry.getValue().isBlank()) {
                merged.put(entry.getKey().trim().toUpperCase(Locale.ROOT), entry.getValue().trim());
            }
        }
        this.stageGuides = Map.copyOf(merged);
    }

    public String guideForStage(String stageCode) {
        if (stageCode == null || stageCode.isBlank()) {
            return "";
        }
        return stageGuides.getOrDefault(stageCode.trim().toUpperCase(Locale.ROOT), "");
    }

    public boolean isLiveEnabled() {
        return apiKey != null && !apiKey.isBlank();
    }

    private static Map<String, String> defaultStageGuides() {
        return Map.of(
                "WARM_UP",
                "开场预热：热情欢迎进场观众，活跃互动氛围并预告本场主推商品亮点与看点，先留人不硬催单",
                "PRODUCT_PITCH",
                "产品讲解：围绕当前商品的真实成分、参数、使用体验与痛点细节讲透，打消疑问建立信任",
                "CLOSING_SALE",
                "福利促单：结合规格价值、品质与售后保障回应顾虑，自然引导点击下方小黄车下单",
                "WRAP_UP",
                "收尾答疑：耐心解答用法、物流与售后问题，总结本场重点并温和引导关注下次开播");
    }
}
