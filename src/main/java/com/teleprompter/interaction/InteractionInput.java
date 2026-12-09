package com.teleprompter.interaction;

import java.util.List;
import java.util.Objects;

public record InteractionInput(
        List<String> messages,
        OnlineUsers onlineUsers,
        ClickTrend clickTrend,
        Rate conversionRate) {

    public InteractionInput {
        Objects.requireNonNull(messages, "messages must not be null");
        Objects.requireNonNull(onlineUsers, "onlineUsers must not be null");
        Objects.requireNonNull(clickTrend, "clickTrend must not be null");
        Objects.requireNonNull(conversionRate, "conversionRate must not be null");
        messages = messages.stream()
                .filter(message -> message != null && !message.isBlank())
                .toList();
    }
}
