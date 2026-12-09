package com.teleprompter.pipeline;

import com.teleprompter.compliance.BannedWordProvider;
import com.teleprompter.persistence.BannedWordRepository;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public class BannedWordDictionary implements BannedWordProvider {

    private static final Logger log = LoggerFactory.getLogger(BannedWordDictionary.class);

    private final BannedWordRepository bannedWordRepository;
    private final boolean preloadOnStartup;
    private volatile Map<String, String> entries = Map.of();

    public BannedWordDictionary(
            BannedWordRepository bannedWordRepository,
            @Value("${teleprompter.banned-words.preload-on-startup:true}")
                    boolean preloadOnStartup) {
        this.bannedWordRepository =
                Objects.requireNonNull(
                        bannedWordRepository, "bannedWordRepository must not be null");
        this.preloadOnStartup = preloadOnStartup;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        if (!preloadOnStartup) {
            return;
        }
        reload();
    }

    public void reload() {
        Map<String, String> loaded = bannedWordRepository.loadAll();
        this.entries = loaded;
        log.info("Loaded {} banned words from MySQL", loaded.size());
    }

    public Map<String, String> entries() {
        return entries;
    }

    @Override
    public Map<String, String> getBannedWords() {
        Map<String, String> current = this.entries;
        if (current.isEmpty() && preloadOnStartup) {
            reload();
            return this.entries;
        }
        return current;
    }
}
