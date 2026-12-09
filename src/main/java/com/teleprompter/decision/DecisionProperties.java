package com.teleprompter.decision;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "teleprompter.decision")
public class DecisionProperties {

    private int minActionScore = 50;

    public int getMinActionScore() {
        return minActionScore;
    }

    public void setMinActionScore(int minActionScore) {
        this.minActionScore = minActionScore;
    }
}
