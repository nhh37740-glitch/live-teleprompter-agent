package com.teleprompter.compliance;

import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
public class DictionaryComplianceGuard implements ComplianceGuard {

    private final BannedWordProvider bannedWordProvider;

    public DictionaryComplianceGuard(BannedWordProvider bannedWordProvider) {
        this.bannedWordProvider =
                Objects.requireNonNull(bannedWordProvider, "bannedWordProvider must not be null");
    }

    @Override
    public ComplianceResult check(String text) {
        Objects.requireNonNull(text, "text must not be null");
        if (text.isBlank()) {
            throw new IllegalArgumentException("text must not be blank");
        }

        Map<String, String> dictionary = bannedWordProvider.getBannedWords();
        if (dictionary == null || dictionary.isEmpty()) {
            return new PassedCompliance(text);
        }

        List<WordEntry> sortedEntries =
                dictionary.entrySet().stream()
                        .filter(
                                e ->
                                        e.getKey() != null
                                                && !e.getKey().isBlank()
                                                && e.getValue() != null)
                        .sorted(
                                Comparator.comparingInt(
                                                (Map.Entry<String, String> e) ->
                                                        e.getKey().length())
                                        .reversed())
                        .map(
                                e ->
                                        new WordEntry(
                                                e.getKey(),
                                                e.getKey().toLowerCase(Locale.ROOT),
                                                e.getValue()))
                        .toList();

        String lowerText = text.toLowerCase(Locale.ROOT);
        StringBuilder sanitized = new StringBuilder(text.length());
        Set<String> hitWords = new LinkedHashSet<>();

        int index = 0;
        while (index < text.length()) {
            WordEntry matched = null;
            for (WordEntry entry : sortedEntries) {
                if (lowerText.startsWith(entry.lowerWord(), index)) {
                    matched = entry;
                    break;
                }
            }
            if (matched != null) {
                sanitized.append(matched.replacement());
                hitWords.add(matched.originalWord());
                index += matched.originalWord().length();
            } else {
                sanitized.append(text.charAt(index));
                index++;
            }
        }

        if (hitWords.isEmpty()) {
            return new PassedCompliance(text);
        }
        return new ReplacedCompliance(sanitized.toString(), List.copyOf(hitWords));
    }

    private record WordEntry(String originalWord, String lowerWord, String replacement) {}
}
