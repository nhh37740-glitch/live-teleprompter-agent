package com.teleprompter.sellingpoint;

import java.util.List;

public interface TextEmbeddingClient {

    boolean isReady();

    List<double[]> embed(List<String> texts);
}
