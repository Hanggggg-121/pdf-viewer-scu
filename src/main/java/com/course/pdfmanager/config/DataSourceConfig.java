package com.course.pdfmanager.config;

import com.course.pdfmanager.common.AppPaths;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;

/**
 * 双数据库模式：
 * 1. 优先连接配置的 MySQL（符合设计说明书 MySQL 8 的要求）；
 * 2. MySQL 不可用时自动降级为本地 H2 文件库，做到换电脑解压即用；
 * 3. 可用 app.db.mode=mysql|h2 强制指定，便于测试与排障。
 */
@Slf4j
@Configuration
public class DataSourceConfig {

    @Bean
    @Primary
    public DataSource dataSource(Environment env) throws Exception {
        String mode = env.getProperty("app.db.mode", "auto").trim().toLowerCase();
        String url = env.getProperty("spring.datasource.url", "");
        String username = env.getProperty("spring.datasource.username", "root");
        String password = env.getProperty("spring.datasource.password", "");

        if (!"h2".equals(mode) && mysqlReachable(url, username, password)) {
            log.info("数据库模式：MySQL（{}）", stripQuery(url));
            return hikari("com.mysql.cj.jdbc.Driver", url, username, password, 10);
        }

        if ("mysql".equals(mode)) {
            throw new IllegalStateException("已强制 MySQL 模式，但数据库连接失败，请检查 MySQL 服务与 config/application.yml");
        }

        String h2Url = "jdbc:h2:file:" + dataDir().toString().replace('\\', '/')
                + "/pdfmanager;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;NON_KEYWORDS=TEXT,TIME;AUTO_SERVER=TRUE";
        log.info("数据库模式：H2 便携文件库（无需安装 MySQL）");
        HikariDataSource ds = hikari("org.h2.Driver", h2Url, "sa", "", 4);
        try (Connection conn = ds.getConnection()) {
            ScriptUtils.executeSqlScript(conn, new ClassPathResource("schema-h2.sql"));
        }
        return ds;
    }

    private Path dataDir() throws Exception {
        Path dir = AppPaths.home().resolve("data");
        Files.createDirectories(dir);
        return dir;
    }

    private boolean mysqlReachable(String url, String username, String password) {
        if (url == null || url.isBlank()) {
            return false;
        }
        String probe = url;
        if (!probe.contains("connectTimeout=")) {
            probe += (probe.contains("?") ? "&" : "?") + "connectTimeout=3000&socketTimeout=5000";
        }
        DriverManager.setLoginTimeout(3);
        try (Connection ignored = DriverManager.getConnection(probe, username, password)) {
            return true;
        } catch (Exception e) {
            log.info("MySQL 不可用，自动切换 H2 便携模式：{}", e.getMessage());
            return false;
        }
    }

    private HikariDataSource hikari(String driver, String url, String username, String password, int poolSize) {
        HikariConfig config = new HikariConfig();
        config.setDriverClassName(driver);
        config.setJdbcUrl(url);
        config.setUsername(username);
        config.setPassword(password);
        config.setMaximumPoolSize(poolSize);
        config.setMinimumIdle(1);
        config.setConnectionTimeout(8000);
        config.setPoolName("pdf-manager-pool");
        return new HikariDataSource(config);
    }

    private String stripQuery(String url) {
        int idx = url.indexOf('?');
        return idx > 0 ? url.substring(0, idx) : url;
    }
}
