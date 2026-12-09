package com.teleprompter.pipeline;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "teleprompter.llm")
public record LlmProperties(String provider, String baseUrl, String apiKey, String model) {

    public boolean isLiveOpenRouterEnabled() {
        return apiKey != null && !apiKey.isBlank();
    }
}
