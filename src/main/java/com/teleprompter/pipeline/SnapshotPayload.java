package com.teleprompter.pipeline;

import com.teleprompter.interaction.ClickTrend;
import com.teleprompter.interaction.Direction;
import com.teleprompter.interaction.InteractionInput;
import com.teleprompter.interaction.OnlineUsers;
import com.teleprompter.interaction.Rate;
import com.teleprompter.stage.LiveStage;
import com.teleprompter.stage.LiveStatus;
import java.util.List;
import java.util.Locale;

public record SnapshotPayload(
        List<String> messages,
        int onlineUsers,
        String clickTrendDirection,
        double clickTrendDelta,
        double conversionRate,
        LiveStage currentStage,
        int elapsedSeconds,
        int plannedSeconds,
        String currentProductId) {

    public InteractionInput toInteractionInput() {
        return new InteractionInput(
                messages == null ? List.of() : messages,
                new OnlineUsers(onlineUsers),
                toClickTrend(),
                new Rate(conversionRate));
    }

    public LiveStatus toLiveStatus() {
        return new LiveStatus(currentStage, elapsedSeconds, plannedSeconds, currentProductId);
    }

    private ClickTrend toClickTrend() {
        if (clickTrendDirection == null
                || clickTrendDirection.isBlank()
                || "FLAT".equalsIgnoreCase(clickTrendDirection)) {
            return new ClickTrend.Flat();
        }
        Direction direction =
                Direction.valueOf(clickTrendDirection.trim().toUpperCase(Locale.ROOT));
        return new ClickTrend.Changed(direction, new Rate(clickTrendDelta));
    }
}
