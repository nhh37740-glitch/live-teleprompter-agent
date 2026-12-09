package com.teleprompter.stage;

import com.teleprompter.interaction.InteractionResult;
import com.teleprompter.interaction.QuestionSignal;
import java.util.Objects;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;

@Service
@EnableConfigurationProperties(StageProperties.class)
public class RuleBasedStageEngine implements StageEngine {

    private final StageProperties properties;

    public RuleBasedStageEngine(StageProperties properties) {
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
    }

    @Override
    public StageAdvice evaluate(LiveStatus status, InteractionResult interaction) {
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(interaction, "interaction must not be null");

        LiveStage current = status.currentStage();
        LiveStage nextStage = nextStageOf(current);

        if (status.elapsedSeconds() > status.plannedSeconds()) {
            if (nextStage != null) {
                return new SwitchToNextStage(
                        current,
                        nextStage,
                        "当前阶段已超时（"
                                + status.elapsedSeconds()
                                + "/"
                                + status.plannedSeconds()
                                + "秒），请立即切换至"
                                + nextStage.name(),
                        new StageScore(properties.getOvertimeScore()));
            }
            return new KeepCurrentStage(
                    current,
                    "收尾答疑阶段已超时，请迅速总结福利并引导自然收尾",
                    new StageScore(properties.getOvertimeScore()));
        }

        if (interaction.highPurchaseIntent()
                && (current == LiveStage.WARM_UP || current == LiveStage.PRODUCT_PITCH)) {
            return new SwitchToNextStage(
                    current,
                    LiveStage.CLOSING_SALE,
                    "观众购买意向高涨，建议提前切入福利促单并引导下单上链接",
                    new StageScore(properties.getHighIntentSwitchScore()));
        }

        double progress = (double) status.elapsedSeconds() / status.plannedSeconds();
        if (nextStage != null && progress >= properties.getSwitchRatioThreshold()) {
            return new SwitchToNextStage(
                    current,
                    nextStage,
                    "当前阶段已播 "
                            + status.elapsedSeconds()
                            + "/"
                            + status.plannedSeconds()
                            + " 秒，临近切换点，建议过渡至"
                            + nextStage.name(),
                    new StageScore(properties.getNearBoundaryScore()));
        }

        boolean clickRateDropping =
                interaction.negativeComments().stream().anyMatch(msg -> msg.contains("点击率明显下滑"));
        if (clickRateDropping) {
            return new KeepCurrentStage(
                    current,
                    "在线人气较高但点击率下滑，请立即抛互动话题与福利钩子引导观众停留点击",
                    new StageScore(properties.getReengagementScore()));
        }

        if (current == LiveStage.CLOSING_SALE
                && !(interaction.questionSignal() instanceof QuestionSignal.None)) {
            return new KeepCurrentStage(
                    current,
                    "促单阶段观众持续发问，请用合规话术回应品质与福利保障并提醒及时下单",
                    new StageScore(properties.getClosingQaScore()));
        }

        return new KeepCurrentStage(
                current, "当前直播节奏平稳，按既定流程继续讲解即可", new StageScore(properties.getIdleKeepScore()));
    }

    private static LiveStage nextStageOf(LiveStage current) {
        return switch (current) {
            case WARM_UP -> LiveStage.PRODUCT_PITCH;
            case PRODUCT_PITCH -> LiveStage.CLOSING_SALE;
            case CLOSING_SALE -> LiveStage.WRAP_UP;
            case WRAP_UP -> null;
        };
    }
}
