package com.teleprompter.pipeline;

public final class RedisKeys {

    private RedisKeys() {}

    public static String product(String skuId) {
        return "teleprompter:product:" + skuId;
    }

    public static String latestSeq(String roomId) {
        return "teleprompter:latest_seq:" + roomId;
    }

    public static String join(String roomId, String eventId) {
        return "teleprompter:join:" + roomId + ":" + eventId;
    }

    public static String cooldown(String roomId, String cooldownKey) {
        return "teleprompter:cooldown:" + roomId + ":" + cooldownKey;
    }

    public static String embedding(String cacheKey) {
        return "teleprompter:emb:" + cacheKey;
    }
}
