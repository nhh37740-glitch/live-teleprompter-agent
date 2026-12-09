package com.teleprompter.interaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class InteractionContractTest {

    @Test
    void onlineUsersAcceptsZeroAndPositiveAndRejectsNegative() {
        assertEquals(0, new OnlineUsers(0).value());
        assertEquals(128, new OnlineUsers(128).value());
        assertThrows(IllegalArgumentException.class, () -> new OnlineUsers(-1));
        assertThrows(IllegalArgumentException.class, () -> new OnlineUsers(Integer.MIN_VALUE));
    }

    @Test
    void rateAcceptsUnitIntervalAndRejectsOutOfRangeOrNaN() {
        assertEquals(0.0, new Rate(0.0).value());
        assertEquals(new Rate(0.0), new Rate(-0.0));
        assertEquals(0.42, new Rate(0.42).value());
        assertEquals(1.0, new Rate(1.0).value());

        assertThrows(IllegalArgumentException.class, () -> new Rate(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> new Rate(Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> new Rate(Double.NEGATIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> new Rate(-0.001));
        assertThrows(IllegalArgumentException.class, () -> new Rate(1.001));
    }

    @Test
    void clickTrendEnforcesValidChangedStateAndSupportsExhaustiveSwitch() {
        ClickTrend flat = new ClickTrend.Flat();
        ClickTrend up = new ClickTrend.Changed(Direction.UP, new Rate(0.15));
        ClickTrend down = new ClickTrend.Changed(Direction.DOWN, new Rate(1.0));

        assertEquals("flat", describeTrend(flat));
        assertEquals("UP:0.15", describeTrend(up));
        assertEquals("DOWN:1.0", describeTrend(down));

        assertThrows(NullPointerException.class, () -> new ClickTrend.Changed(null, new Rate(0.1)));
        assertThrows(NullPointerException.class, () -> new ClickTrend.Changed(Direction.UP, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ClickTrend.Changed(Direction.UP, new Rate(0.0)));
    }

    @Test
    void hotQuestionRejectsBlankTextAndNonPositiveCount() {
        HotQuestion valid = new HotQuestion("怎么领券？", 3);
        assertEquals("怎么领券？", valid.text());
        assertEquals(3, valid.count());

        assertThrows(NullPointerException.class, () -> new HotQuestion(null, 1));
        assertThrows(IllegalArgumentException.class, () -> new HotQuestion("", 1));
        assertThrows(IllegalArgumentException.class, () -> new HotQuestion("   \t\n", 1));
        assertThrows(IllegalArgumentException.class, () -> new HotQuestion("包邮吗", 0));
        assertThrows(IllegalArgumentException.class, () -> new HotQuestion("包邮吗", -2));
    }

    @Test
    void questionSignalNormalRejectsEmptyAndCopiesImmutably() {
        assertThrows(NullPointerException.class, () -> new QuestionSignal.Normal(null));
        assertThrows(IllegalArgumentException.class, () -> new QuestionSignal.Normal(List.of()));

        List<HotQuestion> withNull = new ArrayList<>();
        withNull.add(null);
        assertThrows(NullPointerException.class, () -> new QuestionSignal.Normal(withNull));

        HotQuestion q1 = new HotQuestion("什么时候发货", 5);
        List<HotQuestion> source = new ArrayList<>(List.of(q1));
        QuestionSignal.Normal normal = new QuestionSignal.Normal(source);

        source.add(new HotQuestion("有运费险吗", 2));
        assertEquals(List.of(q1), normal.questions());
        assertThrows(UnsupportedOperationException.class, () -> normal.questions().add(q1));
    }

    @Test
    void questionSignalSpamValidatesTriggerAndCopiesOthersImmutably() {
        HotQuestion trigger = new HotQuestion("刷屏问题", 20);
        HotQuestion other = new HotQuestion("尺码怎么选", 3);

        assertThrows(NullPointerException.class, () -> new QuestionSignal.Spam(null, List.of()));
        assertThrows(NullPointerException.class, () -> new QuestionSignal.Spam(trigger, null));

        List<HotQuestion> othersWithNull = new ArrayList<>();
        othersWithNull.add(null);
        assertThrows(
                NullPointerException.class, () -> new QuestionSignal.Spam(trigger, othersWithNull));

        QuestionSignal.Spam spamNoOthers = new QuestionSignal.Spam(trigger, List.of());
        assertEquals(trigger, spamNoOthers.trigger());
        assertTrue(spamNoOthers.others().isEmpty());

        List<HotQuestion> mutableOthers = new ArrayList<>(List.of(other));
        QuestionSignal.Spam spam = new QuestionSignal.Spam(trigger, mutableOthers);
        mutableOthers.clear();
        assertEquals(List.of(other), spam.others());
        assertThrows(UnsupportedOperationException.class, () -> spam.others().add(other));

        assertEquals("none", describeSignal(new QuestionSignal.None()));
        assertEquals("normal:1", describeSignal(new QuestionSignal.Normal(List.of(other))));
        assertEquals("spam:刷屏问题", describeSignal(spam));
    }

    @Test
    void interactionInputValidatesNonNullFiltersBlankMessagesAndCopiesImmutably() {
        OnlineUsers users = new OnlineUsers(500);
        ClickTrend trend = new ClickTrend.Flat();
        Rate rate = new Rate(0.08);

        assertThrows(
                NullPointerException.class, () -> new InteractionInput(null, users, trend, rate));
        assertThrows(
                NullPointerException.class,
                () -> new InteractionInput(List.of(), null, trend, rate));
        assertThrows(
                NullPointerException.class,
                () -> new InteractionInput(List.of(), users, null, rate));
        assertThrows(
                NullPointerException.class,
                () -> new InteractionInput(List.of(), users, trend, null));

        List<String> rawMessages =
                new ArrayList<>(Arrays.asList("怎么拍", "  ", "", "\n\t", null, "有赠品吗"));
        InteractionInput input = new InteractionInput(rawMessages, users, trend, rate);

        rawMessages.add("后续弹幕");
        assertEquals(List.of("怎么拍", "有赠品吗"), input.messages());
        assertEquals(users, input.onlineUsers());
        assertEquals(trend, input.clickTrend());
        assertEquals(rate, input.conversionRate());
        assertThrows(UnsupportedOperationException.class, () -> input.messages().add("x"));
    }

    @Test
    void interactionResultValidatesNonNullAndCopiesNegativeCommentsImmutably() {
        QuestionSignal signal = new QuestionSignal.None();

        assertThrows(
                NullPointerException.class, () -> new InteractionResult(null, List.of(), false));
        assertThrows(NullPointerException.class, () -> new InteractionResult(signal, null, false));

        List<String> commentsWithNull = new ArrayList<>();
        commentsWithNull.add(null);
        assertThrows(
                NullPointerException.class,
                () -> new InteractionResult(signal, commentsWithNull, true));

        List<String> mutableNegatives = new ArrayList<>(List.of("太贵了"));
        InteractionResult result = new InteractionResult(signal, mutableNegatives, true);

        mutableNegatives.add("发货太慢");
        assertEquals(signal, result.questionSignal());
        assertEquals(List.of("太贵了"), result.negativeComments());
        assertTrue(result.highPurchaseIntent());
        assertThrows(UnsupportedOperationException.class, () -> result.negativeComments().add("x"));

        InteractionResult lowIntent = new InteractionResult(signal, List.of(), false);
        assertFalse(lowIntent.highPurchaseIntent());
    }

    private static String describeTrend(ClickTrend trend) {
        return switch (trend) {
            case ClickTrend.Flat() -> "flat";
            case ClickTrend.Changed(Direction direction, Rate delta) ->
                    direction + ":" + delta.value();
        };
    }

    private static String describeSignal(QuestionSignal signal) {
        return switch (signal) {
            case QuestionSignal.None() -> "none";
            case QuestionSignal.Normal(List<HotQuestion> questions) -> "normal:" + questions.size();
            case QuestionSignal.Spam(HotQuestion trigger, List<HotQuestion> ignored) ->
                    "spam:" + trigger.text();
        };
    }
}
