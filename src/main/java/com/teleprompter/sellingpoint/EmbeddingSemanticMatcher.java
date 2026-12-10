package com.teleprompter.sellingpoint;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class EmbeddingSemanticMatcher {

    private static final Logger log = LoggerFactory.getLogger(EmbeddingSemanticMatcher.class);

    private final TextEmbeddingClient embeddingClient;
    private final SellingPointEmbeddingProperties properties;

    public EmbeddingSemanticMatcher(
            TextEmbeddingClient embeddingClient, SellingPointEmbeddingProperties properties) {
        this.embeddingClient =
                Objects.requireNonNull(embeddingClient, "embeddingClient must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
    }

    public boolean isEnabled() {
        return properties.isEnabled() && embeddingClient.isReady();
    }

    public Optional<SemanticHit> match(Product product, String questionText) {
        if (questionText == null || questionText.isBlank()) {
            return Optional.empty();
        }
        return matchFirst(product, List.of(questionText)).map(BatchSemanticHit::hit);
    }

    public Optional<BatchSemanticHit> matchFirst(Product product, List<String> questionTexts) {
        Map<Integer, SemanticHit> matches = matchAll(product, questionTexts);
        if (matches.isEmpty()) {
            return Optional.empty();
        }
        Map.Entry<Integer, SemanticHit> first = matches.entrySet().iterator().next();
        return Optional.of(new BatchSemanticHit(first.getKey(), first.getValue()));
    }

    public Map<Integer, SemanticHit> matchAll(Product product, List<String> questionTexts) {
        Objects.requireNonNull(product, "product must not be null");
        if (questionTexts == null || questionTexts.isEmpty() || !isEnabled()) {
            return Map.of();
        }
        List<IndexedQuestion> validQuestions = new ArrayList<>();
        for (int i = 0; i < questionTexts.size(); i++) {
            String raw = questionTexts.get(i);
            if (raw != null && !raw.isBlank()) {
                validQuestions.add(new IndexedQuestion(i, raw.trim()));
            }
        }
        if (validQuestions.isEmpty()) {
            return Map.of();
        }
        List<KnowledgePassage> passages = buildPassages(product);
        if (passages.isEmpty()) {
            return Map.of();
        }
        try {
            List<String> inputs = new ArrayList<>(validQuestions.size() + passages.size());
            for (IndexedQuestion q : validQuestions) {
                inputs.add(q.text());
            }
            for (KnowledgePassage passage : passages) {
                inputs.add(passage.embeddingText());
            }
            List<double[]> vectors = embeddingClient.embed(inputs);
            if (vectors.size() != inputs.size()) {
                return Map.of();
            }
            Map<Integer, SemanticHit> hits = new LinkedHashMap<>();
            int passageOffset = validQuestions.size();
            for (int qi = 0; qi < validQuestions.size(); qi++) {
                IndexedQuestion question = validQuestions.get(qi);
                double[] queryVector = vectors.get(qi);
                double bestSimilarity = -1.0;
                KnowledgePassage bestPassage = null;
                for (int pi = 0; pi < passages.size(); pi++) {
                    double similarity =
                            cosineSimilarity(queryVector, vectors.get(passageOffset + pi));
                    if (similarity > bestSimilarity) {
                        bestSimilarity = similarity;
                        bestPassage = passages.get(pi);
                    }
                }
                if (bestPassage != null && bestSimilarity >= properties.getSimilarityThreshold()) {
                    log.info(
                            "semantic_selling_point_hit skuId={} question={} similarity={} label={}",
                            product.skuId().value(),
                            question.text(),
                            String.format(java.util.Locale.ROOT, "%.4f", bestSimilarity),
                            bestPassage.label());
                    hits.put(
                            question.originalIndex(),
                            new SemanticHit(
                                    bestPassage.label(), bestPassage.text(), bestSimilarity));
                }
            }
            return hits;
        } catch (RuntimeException ex) {
            log.warn(
                    "Semantic selling-point matching failed for skuId={}; skipping fallback: {}",
                    product.skuId().value(),
                    ex.getMessage());
            return Map.of();
        }
    }

    private static List<KnowledgePassage> buildPassages(Product product) {
        List<KnowledgePassage> passages = new ArrayList<>();
        if (!product.highlights().isEmpty()) {
            for (int i = 0; i < product.highlights().size(); i++) {
                String highlight = product.highlights().get(i);
                String label = deriveDeterministicLabel(highlight, i);
                String embeddingText = buildEmbeddingText(product.name(), highlight);
                passages.add(new KnowledgePassage(label, highlight, embeddingText));
            }
            return passages;
        }
        String ingredientSummary =
                product.ingredients().isEmpty()
                        ? product.spec()
                        : String.join("、", product.ingredients());
        for (String benefit : product.benefits()) {
            String fallbackPassage = product.name() + "，" + benefit + "，" + ingredientSummary;
            passages.add(new KnowledgePassage(benefit, fallbackPassage, fallbackPassage));
        }
        return passages;
    }

    private static String buildEmbeddingText(String productName, String highlight) {
        if (highlight.startsWith(productName)) {
            return highlight;
        }
        return productName + "：" + highlight;
    }

    static String deriveDeterministicLabel(String highlight, int index) {
        String trimmed = highlight.trim();
        int splitIdx = -1;
        for (int i = 0; i < trimmed.length(); i++) {
            char ch = trimmed.charAt(i);
            if (ch == '，' || ch == ',' || ch == '、' || ch == '；' || ch == ';' || ch == '：'
                    || ch == ':') {
                splitIdx = i;
                break;
            }
        }
        String head = splitIdx > 0 ? trimmed.substring(0, splitIdx).trim() : trimmed;
        if (head.length() > 14) {
            head = head.substring(0, 14);
        }
        return head.isBlank() ? "核心卖点" + (index + 1) : head;
    }

    static double cosineSimilarity(double[] a, double[] b) {
        if (a == null || b == null || a.length == 0 || a.length != b.length) {
            return 0.0;
        }
        double dot = 0.0;
        double normA = 0.0;
        double normB = 0.0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            normA += a[i] * a[i];
            normB += b[i] * b[i];
        }
        if (normA <= 0.0 || normB <= 0.0) {
            return 0.0;
        }
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }

    private record IndexedQuestion(int originalIndex, String text) {}

    private record KnowledgePassage(String label, String text, String embeddingText) {}

    public record SemanticHit(String benefit, String matchedPassage, double similarity) {}

    public record BatchSemanticHit(int candidateIndex, SemanticHit hit) {}
}
