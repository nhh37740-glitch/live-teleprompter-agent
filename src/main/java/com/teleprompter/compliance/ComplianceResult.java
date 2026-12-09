package com.teleprompter.compliance;

public sealed interface ComplianceResult permits PassedCompliance, ReplacedCompliance {

    String cleanText();
}
