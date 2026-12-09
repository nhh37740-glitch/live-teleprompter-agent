package com.teleprompter.compliance;

import java.util.Map;

public interface BannedWordProvider {

    Map<String, String> getBannedWords();
}
