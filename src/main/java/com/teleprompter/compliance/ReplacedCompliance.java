package com.teleprompter.compliance;

import java.util.List;
import java.util.Objects;

public record ReplacedCompliance(
        String cleanText,
        List<String> hitBannedWords) implements ComplianceResult {

    public ReplacedCompliance {
        Objects.requireNonNull(cleanText, "cleanText must not be null");
        Objects.requireNonNull(hitBannedWords, "hitBannedWords must not be null");
        if (cleanText.isBlank()) {
            throw new IllegalArgumentException("cleanText must not be blank");
        }
        hitBannedWords = hitBannedWords.stream()
                .filter(word -> word != null && !word.isBlank())
                .toList();
        if (hitBannedWords.isEmpty()) {
            throw new IllegalArgumentException("hitBannedWords must not be empty");
        }
    }
}
