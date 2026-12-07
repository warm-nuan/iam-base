package com.iambase.bootstrap;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 存量库的幂等结构迁移：schema.sql 只做 CREATE TABLE IF NOT EXISTS，
 * 已存在的表不会长出新列（MySQL 也没有 ADD COLUMN IF NOT EXISTS），
 * 因此在这里按 information_schema 判断后再 ALTER。
 * 新增列时在 MIGRATIONS 里登记一条即可，顺序执行、幂等可重入。
 */
@Slf4j
@Component
@Order(1)
public class SchemaMigrator implements CommandLineRunner {

    /** {列定义}：均要求可重复执行（存在即跳过） */
    private static final String[] MIGRATIONS = {
            "ALTER TABLE sys_user ADD COLUMN must_change_pwd TINYINT NOT NULL DEFAULT 0 "
                    + "COMMENT '管理员发放的初始密码：1=登录后强制修改'",
    };

    private final JdbcTemplate jdbc;

    public SchemaMigrator(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void run(String... args) {
        for (String ddl : MIGRATIONS) {
            String table = tableOf(ddl);
            String column = columnOf(ddl);
            List<Map<String, Object>> existing = jdbc.queryForList(
                    "SELECT column_name FROM information_schema.columns "
                            + "WHERE table_schema = DATABASE() AND table_name = ? AND column_name = ?",
                    table, column);
            if (existing.isEmpty()) {
                jdbc.execute(ddl);
                log.info("结构迁移：{} 增加 {}", table, column);
            }
        }
    }

    /** "ALTER TABLE <t> ADD COLUMN <c> ..." → t */
    private String tableOf(String ddl) {
        String[] parts = ddl.split("\\s+");
        return parts[2];
    }

    /** "ALTER TABLE <t> ADD COLUMN <c> ..." → c */
    private String columnOf(String ddl) {
        String[] parts = ddl.split("\\s+");
        return parts[5];
    }
}
