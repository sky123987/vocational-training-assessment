package com.skillproof.config;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 兼容性 schema 迁移：JPA ddl-auto=update 不会修改已有列的 NOT NULL 约束。
 * 这里幂等修正 training_tasks 的可空列，使其与实体定义一致。
 */
@Component
@Order(0)
public class SchemaCompatibilityMigration implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SchemaCompatibilityMigration.class);

    private final JdbcTemplate jdbcTemplate;

    public SchemaCompatibilityMigration(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(ApplicationArguments args) {
        ensureNullable("training_tasks", "deadline", "DATETIME(6)");
        ensureNullable("training_tasks", "description", "LONGTEXT");
    }

    private void ensureNullable(String table, String column, String type) {
        try {
            List<String> nullable = jdbcTemplate.queryForList(
                    "SELECT IS_NULLABLE FROM information_schema.columns "
                            + "WHERE table_schema = DATABASE() AND table_name = ? AND column_name = ?",
                    String.class, table, column);
            if (!nullable.isEmpty() && "NO".equalsIgnoreCase(nullable.get(0))) {
                jdbcTemplate.execute("ALTER TABLE " + table + " MODIFY COLUMN " + column + " " + type + " NULL");
                log.info("schema migration applied: {}.{} set NULLABLE", table, column);
            }
        } catch (Exception e) {
            log.warn("schema migration skipped for {}.{}: {}", table, column, e.getClass().getSimpleName());
        }
    }
}