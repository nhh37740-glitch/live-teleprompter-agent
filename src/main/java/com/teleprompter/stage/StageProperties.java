package com.teleprompter.stage;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "teleprompter.stage")
public class StageProperties {

    private double switchRatioThreshold = 0.85;
    private int overtimeScore = 90;
    private int highIntentSwitchScore = 88;
    private int reengagementScore = 82;
    private int nearBoundaryScore = 80;
    private int closingQaScore = 72;
    private int idleKeepScore = 30;

    public double getSwitchRatioThreshold() {
        return switchRatioThreshold;
    }

    public void setSwitchRatioThreshold(double switchRatioThreshold) {
        this.switchRatioThreshold = switchRatioThreshold;
    }

    public int getOvertimeScore() {
        return overtimeScore;
    }

    public void setOvertimeScore(int overtimeScore) {
        this.overtimeScore = overtimeScore;
    }

    public int getHighIntentSwitchScore() {
        return highIntentSwitchScore;
    }

    public void setHighIntentSwitchScore(int highIntentSwitchScore) {
        this.highIntentSwitchScore = highIntentSwitchScore;
    }

    public int getReengagementScore() {
        return reengagementScore;
    }

    public void setReengagementScore(int reengagementScore) {
        this.reengagementScore = reengagementScore;
    }

    public int getNearBoundaryScore() {
        return nearBoundaryScore;
    }

    public void setNearBoundaryScore(int nearBoundaryScore) {
        this.nearBoundaryScore = nearBoundaryScore;
    }

    public int getClosingQaScore() {
        return closingQaScore;
    }

    public void setClosingQaScore(int closingQaScore) {
        this.closingQaScore = closingQaScore;
    }

    public int getIdleKeepScore() {
        return idleKeepScore;
    }

    public void setIdleKeepScore(int idleKeepScore) {
        this.idleKeepScore = idleKeepScore;
    }
}
