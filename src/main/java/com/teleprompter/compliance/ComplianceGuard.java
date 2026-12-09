package com.teleprompter.compliance;

public interface ComplianceGuard {

    ComplianceResult check(String text);
}
