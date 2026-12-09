package com.teleprompter.sellingpoint;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "teleprompter.selling-point")
public class SellingPointProperties {

    private int spamBaseScore = 92;
    private int normalQuestionScore = 78;
    private int negativePriceScore = 85;

    public int getSpamBaseScore() {
        return spamBaseScore;
    }

    public void setSpamBaseScore(int spamBaseScore) {
        this.spamBaseScore = spamBaseScore;
    }

    public int getNormalQuestionScore() {
        return normalQuestionScore;
    }

    public void setNormalQuestionScore(int normalQuestionScore) {
        this.normalQuestionScore = normalQuestionScore;
    }

    public int getNegativePriceScore() {
        return negativePriceScore;
    }

    public void setNegativePriceScore(int negativePriceScore) {
        this.negativePriceScore = negativePriceScore;
    }
}
