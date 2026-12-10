package com.teleprompter.pipeline;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "teleprompter.ingestion")
public class SnapshotBatchWindowProperties {

    private int batchWindowSeconds = 15;

    public int getBatchWindowSeconds() {
        return batchWindowSeconds;
    }

    public void setBatchWindowSeconds(int batchWindowSeconds) {
        this.batchWindowSeconds = Math.max(0, batchWindowSeconds);
    }
}
