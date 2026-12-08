package com.iambase.bootstrap;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 存量库的幂等结构迁移：列已存在就跳过，不存在才 ALTER */
@ExtendWith(MockitoExtension.class)
class SchemaMigratorTest {

    private static final String MUST_CHANGE_PWD_DDL =
            "ALTER TABLE sys_user ADD COLUMN must_change_pwd TINYINT NOT NULL DEFAULT 0 "
                    + "COMMENT '管理员发放的初始密码：1=登录后强制修改'";

    @Mock
    private JdbcTemplate jdbc;

    @Test
    void appliesMissingColumn() {
        when(jdbc.queryForList(anyString(), eq("sys_user"), eq("must_change_pwd"))).thenReturn(List.of());

        new SchemaMigrator(jdbc).run();

        verify(jdbc, times(1)).execute(MUST_CHANGE_PWD_DDL);
    }

    @Test
    void skipsWhenColumnAlreadyExists() {
        when(jdbc.queryForList(anyString(), eq("sys_user"), eq("must_change_pwd")))
                .thenReturn(List.of(Map.of("COLUMN_NAME", "must_change_pwd")));

        new SchemaMigrator(jdbc).run();

        verify(jdbc, never()).execute(anyString());
    }

    @Test
    void columnLookupIsScopedToTheCurrentSchema() {
        when(jdbc.queryForList(anyString(), eq("sys_user"), eq("must_change_pwd")))
                .thenReturn(List.of(Map.of("column_name", "must_change_pwd")));

        new SchemaMigrator(jdbc).run();

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForList(sql.capture(), eq("sys_user"), eq("must_change_pwd"));
        // 必须限定 table_schema = DATABASE()：同实例上别的库有这一列，不代表本库有
        assertTrue(sql.getValue().contains("table_schema = DATABASE()"), sql.getValue());
        assertTrue(sql.getValue().contains("table_name = ?") && sql.getValue().contains("column_name = ?"),
                sql.getValue());
    }

    @Test
    void runningTwiceIsIdempotent() {
        when(jdbc.queryForList(anyString(), eq("sys_user"), eq("must_change_pwd")))
                .thenReturn(List.of(), List.of(Map.of("column_name", "must_change_pwd")));

        SchemaMigrator migrator = new SchemaMigrator(jdbc);
        migrator.run();
        migrator.run();

        verify(jdbc, times(1)).execute(anyString());
    }

    @Test
    void everyRegisteredMigrationIsParsableByTheColumnLookup() throws Exception {
        // 迁移登记格式是解析器的契约（"ALTER TABLE <表> ADD COLUMN <列> …"），登记错格式的条目
        // 会查错列、进而在每次启动时重复 ALTER 报错
        Field field = SchemaMigrator.class.getDeclaredField("MIGRATIONS");
        field.setAccessible(true);
        String[] migrations = (String[]) field.get(null);

        assertTrue(migrations.length >= 1);
        Pattern format = Pattern.compile("^ALTER TABLE (?<table>[a-z_]+) ADD COLUMN (?<column>[a-z_]+) ");
        for (String ddl : migrations) {
            Matcher m = format.matcher(ddl);
            assertTrue(m.find(), "迁移语句必须以 ALTER TABLE <表> ADD COLUMN <列> 开头: " + ddl);
            // 解析器按空白切分取第 3 / 第 6 个词作为表名 / 列名
            String[] words = ddl.trim().split("\\s+");
            assertEquals(m.group("table"), words[2], ddl);
            assertEquals(m.group("column"), words[5], ddl);
        }
    }

    @Test
    void mustChangePwdColumnIsRegisteredForPreExistingDatabases() throws Exception {
        // schema.sql 只覆盖全新安装；给 sys_user 加的列必须同时在这里登记
        Field field = SchemaMigrator.class.getDeclaredField("MIGRATIONS");
        field.setAccessible(true);
        List<String> migrations = List.of((String[]) field.get(null));

        assertTrue(migrations.contains(MUST_CHANGE_PWD_DDL),
                "sys_user.must_change_pwd 的迁移登记被改动: " + migrations);
    }
}
