package com.teleprompter.sellingpoint;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "teleprompter.selling-point")
public class SellingPointProperties {

    private int spamBaseScore = 92;
    private int normalQuestionScore = 78;
    private int negativePriceScore = 85;
    private int maxEvaluatedQuestions = 10;
    private int maxMatchedPoints = 3;
    private int maxQuestionsPerPoint = 3;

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

    public int getMaxEvaluatedQuestions() {
        return maxEvaluatedQuestions;
    }

    public void setMaxEvaluatedQuestions(int maxEvaluatedQuestions) {
        this.maxEvaluatedQuestions = Math.max(1, maxEvaluatedQuestions);
    }

    public int getMaxMatchedPoints() {
        return maxMatchedPoints;
    }

    public void setMaxMatchedPoints(int maxMatchedPoints) {
        this.maxMatchedPoints = Math.max(1, maxMatchedPoints);
    }

    public int getMaxQuestionsPerPoint() {
        return maxQuestionsPerPoint;
    }

    public void setMaxQuestionsPerPoint(int maxQuestionsPerPoint) {
        this.maxQuestionsPerPoint = Math.max(1, maxQuestionsPerPoint);
    }
}
