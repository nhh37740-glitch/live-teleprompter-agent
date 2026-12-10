package com.teleprompter.sellingpoint;

import java.util.Optional;

public interface EmbeddingCache {

    Optional<double[]> get(String cacheKey);

    void put(String cacheKey, double[] vector);
}
