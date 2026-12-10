package com.teleprompter.sellingpoint;

import java.util.ArrayList;
import java.util.List;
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
        Objects.requireNonNull(product, "product must not be null");
        if (questionText == null || questionText.isBlank() || !isEnabled()) {
            return Optional.empty();
        }
        List<KnowledgePassage> passages = buildPassages(product);
        if (passages.isEmpty()) {
            return Optional.empty();
        }
        try {
            List<String> inputs = new ArrayList<>(passages.size() + 1);
            inputs.add(questionText.trim());
            for (KnowledgePassage passage : passages) {
                inputs.add(passage.text());
            }
            List<double[]> vectors = embeddingClient.embed(inputs);
            if (vectors.size() != inputs.size()) {
                return Optional.empty();
            }
            double[] queryVector = vectors.getFirst();
            double bestSimilarity = -1.0;
            KnowledgePassage bestPassage = null;
            for (int i = 0; i < passages.size(); i++) {
                double similarity = cosineSimilarity(queryVector, vectors.get(i + 1));
                if (similarity > bestSimilarity) {
                    bestSimilarity = similarity;
                    bestPassage = passages.get(i);
                }
            }
            if (bestPassage != null && bestSimilarity >= properties.getSimilarityThreshold()) {
                log.info(
                        "semantic_selling_point_hit skuId={} question={} similarity={} label={}",
                        product.skuId().value(),
                        questionText,
                        String.format(java.util.Locale.ROOT, "%.4f", bestSimilarity),
                        bestPassage.label());
                return Optional.of(
                        new SemanticHit(bestPassage.label(), bestPassage.text(), bestSimilarity));
            }
            return Optional.empty();
        } catch (RuntimeException ex) {
            log.warn(
                    "Semantic selling-point matching failed for skuId={}; skipping fallback: {}",
                    product.skuId().value(),
                    ex.getMessage());
            return Optional.empty();
        }
    }

    private static List<KnowledgePassage> buildPassages(Product product) {
        List<KnowledgePassage> passages = new ArrayList<>();
        if (!product.highlights().isEmpty()) {
            for (int i = 0; i < product.highlights().size(); i++) {
                String highlight = product.highlights().get(i);
                String label = deriveDeterministicLabel(highlight, i);
                passages.add(new KnowledgePassage(label, highlight));
            }
            return passages;
        }
        String ingredientSummary =
                product.ingredients().isEmpty()
                        ? product.spec()
                        : String.join("、", product.ingredients());
        for (String benefit : product.benefits()) {
            passages.add(
                    new KnowledgePassage(
                            benefit, product.name() + "，" + benefit + "，" + ingredientSummary));
        }
        return passages;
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

    private record KnowledgePassage(String label, String text) {}

    public record SemanticHit(String benefit, String matchedPassage, double similarity) {}
}
