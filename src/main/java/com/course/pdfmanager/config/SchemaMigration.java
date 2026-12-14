package com.course.pdfmanager.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;

/**
 * 兼容旧数据库：把分类名的全局唯一约束改为“同一父分类下唯一”，
 * 这样不同父分类可以使用同名子分类（设计说明书允许的分类树结构）。
 */
@Slf4j
@Component
@Order(0)
@RequiredArgsConstructor
public class SchemaMigration implements CommandLineRunner {

    private final JdbcTemplate jdbcTemplate;
    private final DataSource dataSource;

    @Override
    public void run(String... args) {
        try {
            String product;
            try (Connection connection = dataSource.getConnection()) {
                product = connection.getMetaData().getDatabaseProductName();
            }
            if (product != null && product.toLowerCase().contains("h2")) {
                try {
                    jdbcTemplate.execute("ALTER TABLE t_category DROP CONSTRAINT IF EXISTS uniq_cat_name");
                } catch (Exception e) {
                    log.debug("H2 分类旧约束不存在或已迁移: {}", e.getMessage());
                }
                try {
                    jdbcTemplate.execute("ALTER TABLE t_category ADD CONSTRAINT uk_cat_parent_name "
                            + "UNIQUE (parent_id, cat_name)");
                } catch (Exception e) {
                    log.debug("H2 分类新约束已存在: {}", e.getMessage());
                }
            } else if (product != null && product.toLowerCase().contains("mysql")) {
                try {
                    jdbcTemplate.execute("ALTER TABLE t_category DROP INDEX uniq_cat_name");
                } catch (Exception e) {
                    log.debug("MySQL 分类旧索引不存在或已迁移: {}", e.getMessage());
                }
                try {
                    jdbcTemplate.execute("ALTER TABLE t_category ADD UNIQUE KEY uk_cat_parent_name "
                            + "(parent_id, cat_name)");
                } catch (Exception e) {
                    log.debug("MySQL 分类新索引已存在: {}", e.getMessage());
                }
            }
            log.info("分类唯一约束检查完成（数据库：{}）", product);
            migrateArchiveColumns(product);
        } catch (Exception e) {
            log.warn("分类唯一约束迁移失败，将沿用现有约束：{}", e.getMessage());
        }
    }

    private void migrateArchiveColumns(String product) {
        boolean h2 = product != null && product.toLowerCase().contains("h2");
        String timeType = h2 ? "DATETIME" : "DATETIME NULL";
        String[] statements = {
                "ALTER TABLE t_document ADD COLUMN " + (h2 ? "IF NOT EXISTS " : "")
                        + "archived_at " + timeType,
                "ALTER TABLE t_document ADD COLUMN " + (h2 ? "IF NOT EXISTS " : "") + "archived_by INT"
        };
        for (String sql : statements) {
            try {
                jdbcTemplate.execute(sql);
                log.info("归档字段迁移成功：{}", sql);
            } catch (Exception e) {
                log.debug("归档字段已存在或无需迁移：{}", e.getMessage());
            }
        }
    }
}
