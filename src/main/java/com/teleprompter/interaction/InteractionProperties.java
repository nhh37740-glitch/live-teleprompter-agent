package com.teleprompter.interaction;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "teleprompter.interaction")
public class InteractionProperties {

    private int spamThreshold = 3;
    private double highIntentConversionRate = 0.20;
    private double highIntentClickDelta = 0.20;
    private int highIntentKeywordHits = 2;
    private double dropClickDeltaThreshold = 0.20;
    private int dropOnlineUsersThreshold = 1000;
    private List<String> intentKeywords = List.of("上链接", "怎么买", "拍", "上车", "下单", "链接", "抢");
    private List<String> negativeKeywords =
            List.of("贵", "不划算", "差", "慢", "退货", "难用", "不好", "踩雷", "智商税");
    private List<String> hesitantKeywords = List.of("先看看", "观望", "再想想", "犹豫");
    private List<String> questionIndicators =
            List.of(
                    "?", "？", "吗", "么", "怎么样", "好吗", "行吗", "能用", "能喝", "强不强", "大不大", "暖和", "几分钟",
                    "多少", "啥", "什么");

    public int getSpamThreshold() {
        return spamThreshold;
    }

    public void setSpamThreshold(int spamThreshold) {
        this.spamThreshold = spamThreshold;
    }

    public double getHighIntentConversionRate() {
        return highIntentConversionRate;
    }

    public void setHighIntentConversionRate(double highIntentConversionRate) {
        this.highIntentConversionRate = highIntentConversionRate;
    }

    public double getHighIntentClickDelta() {
        return highIntentClickDelta;
    }

    public void setHighIntentClickDelta(double highIntentClickDelta) {
        this.highIntentClickDelta = highIntentClickDelta;
    }

    public int getHighIntentKeywordHits() {
        return highIntentKeywordHits;
    }

    public void setHighIntentKeywordHits(int highIntentKeywordHits) {
        this.highIntentKeywordHits = highIntentKeywordHits;
    }

    public double getDropClickDeltaThreshold() {
        return dropClickDeltaThreshold;
    }

    public void setDropClickDeltaThreshold(double dropClickDeltaThreshold) {
        this.dropClickDeltaThreshold = dropClickDeltaThreshold;
    }

    public int getDropOnlineUsersThreshold() {
        return dropOnlineUsersThreshold;
    }

    public void setDropOnlineUsersThreshold(int dropOnlineUsersThreshold) {
        this.dropOnlineUsersThreshold = dropOnlineUsersThreshold;
    }

    public List<String> getIntentKeywords() {
        return List.copyOf(intentKeywords);
    }

    public void setIntentKeywords(List<String> intentKeywords) {
        this.intentKeywords = intentKeywords == null ? List.of() : List.copyOf(intentKeywords);
    }

    public List<String> getNegativeKeywords() {
        return List.copyOf(negativeKeywords);
    }

    public void setNegativeKeywords(List<String> negativeKeywords) {
        this.negativeKeywords =
                negativeKeywords == null ? List.of() : List.copyOf(negativeKeywords);
    }

    public List<String> getHesitantKeywords() {
        return List.copyOf(hesitantKeywords);
    }

    public void setHesitantKeywords(List<String> hesitantKeywords) {
        this.hesitantKeywords =
                hesitantKeywords == null ? List.of() : List.copyOf(hesitantKeywords);
    }

    public List<String> getQuestionIndicators() {
        return List.copyOf(questionIndicators);
    }

    public void setQuestionIndicators(List<String> questionIndicators) {
        this.questionIndicators =
                questionIndicators == null ? List.of() : List.copyOf(questionIndicators);
    }
}
