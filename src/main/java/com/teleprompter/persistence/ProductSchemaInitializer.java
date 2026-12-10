package com.teleprompter.persistence;

import jakarta.annotation.PostConstruct;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class ProductSchemaInitializer {

    private static final Logger log = LoggerFactory.getLogger(ProductSchemaInitializer.class);

    private final JdbcTemplate jdbcTemplate;

    public ProductSchemaInitializer(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate must not be null");
    }

    @PostConstruct
    void ensureHighlightsColumnExists() {
        try {
            Integer count =
                    jdbcTemplate.queryForObject(
                            "SELECT COUNT(*) FROM information_schema.columns "
                                    + "WHERE table_schema = DATABASE() "
                                    + "AND table_name = 'products' "
                                    + "AND column_name = 'highlights'",
                            Integer.class);
            if (count != null && count == 0) {
                jdbcTemplate.execute(
                        "ALTER TABLE products ADD COLUMN highlights JSON NULL AFTER benefits");
                log.info("Added missing highlights JSON column to products table");
            }
        } catch (RuntimeException ex) {
            log.warn("Skipped products.highlights schema migration check: {}", ex.getMessage());
        }
    }
}
