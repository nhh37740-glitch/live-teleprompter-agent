package com.teleprompter.compliance;

import java.util.Objects;

public record PassedCompliance(String cleanText) implements ComplianceResult {

    public PassedCompliance {
        Objects.requireNonNull(cleanText, "cleanText must not be null");
        if (cleanText.isBlank()) {
            throw new IllegalArgumentException("cleanText must not be blank");
        }
    }
}
