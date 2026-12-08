package com.iambase.it;

import com.fasterxml.jackson.databind.JsonNode;
import com.iambase.bootstrap.DataSeeder;
import com.iambase.bootstrap.SchemaMigrator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 菜单树对着种子数据的行为，以及启动期两件事（结构迁移、种子）在真实库上的幂等性。
 */
class MenuTreeAndBootstrapIntegrationTest extends ApiIntegrationTest {

    private static final long SYSTEM_DIR = 1L;
    private static final long USER_PAGE = 2L;

    @Autowired
    private SchemaMigrator schemaMigrator;
    @Autowired
    private DataSeeder dataSeeder;

    private static JsonNode find(JsonNode nodes, String id) {
        for (JsonNode node : nodes) {
            if (id.equals(node.path("id").asText())) {
                return node;
            }
            JsonNode deeper = find(node.path("children"), id);
            if (!deeper.isMissingNode()) {
                return deeper;
            }
        }
        return com.fasterxml.jackson.databind.node.MissingNode.getInstance();
    }

    private static long sizeOf(JsonNode nodes) {
        long count = 0;
        for (JsonNode node : nodes) {
            count += 1 + sizeOf(node.path("children"));
        }
        return count;
    }

    @Test
    @Transactional
    void disablingADirectoryHidesItsWholeSubtreeButStaysEditable() throws Exception {
        String token = superAdminToken();

        Result before = get("/api/admin/auth/menus", token);
        assertTrue(sizeOf(before.data()) >= 7, "超管的动态菜单应包含全部启用的页面: " + sizeOf(before.data()));
        assertFalse(find(before.data(), "2").isMissingNode());

        rawUpdate("update sys_menu set status = 0 where id = ?", SYSTEM_DIR);

        Result after = get("/api/admin/auth/menus", token);
        assertTrue(find(after.data(), "1").isMissingNode());
        assertTrue(find(after.data(), "2").isMissingNode(), "停用目录下的页面不能被顶到侧边栏顶层");
        long subtree = 1 + sizeOf(find(before.data(), "1").path("children"));
        assertEquals(sizeOf(before.data()) - subtree, sizeOf(after.data()),
                "连同子树一起收起，其余菜单不受影响");

        // 菜单管理页仍按库里的原样展示，停用的目录可以在这里改回来
        Result management = get("/api/admin/menus", token);
        assertEquals(0, management.code(), management.msg());
        JsonNode disabled = find(management.data(), "1");
        assertFalse(disabled.isMissingNode());
        assertFalse(find(disabled.path("children"), "2").isMissingNode());
    }

    @Test
    @Transactional
    void disablingADirectoryHidesItsSubtreeForUsersBoundToItToo() throws Exception {
        String admin = superAdminToken();
        assertEquals(0, post("/api/admin/roles", bodyOf("code", "it_menu_role", "name", "菜单"), admin).code());
        long roleId = oneLong("select id from sys_role where code = 'it_menu_role'");
        assertEquals(0, put("/api/admin/roles/" + roleId + "/menus",
                bodyOf("menuIds", java.util.List.of(SYSTEM_DIR, USER_PAGE)), admin).code());
        assertEquals(0, post("/api/admin/users", bodyOf("username", "it_menu_user", "password", "Temp#Pass1",
                "roleIds", java.util.List.of(roleId)), admin).code());
        String token = activatedToken("it_menu_user", "Temp#Pass1");

        Result before = get("/api/admin/auth/menus", token);
        assertEquals(1, before.data().size());
        assertFalse(find(before.data(), "2").isMissingNode());

        rawUpdate("update sys_menu set status = 0 where id = ?", SYSTEM_DIR);

        // 之前：停用的父菜单被 SQL 滤掉，子页面「找不到父级」而被提升为根
        assertEquals(0, get("/api/admin/auth/menus", token).data().size());
    }

    @Test
    void schemaMigratorAddsMissingColumnsAndCanBeRunRepeatedly() {
        String columnExists = "select count(*) from information_schema.columns "
                + "where table_schema = database() and table_name = 'sys_user' and column_name = 'must_change_pwd'";

        // 模拟「加列之前就建好的老库」。drop 会丢掉这一列的现有取值：先备份，补回列之后还原，
        // 否则种子管理员等账号的 must_change_pwd 会被悄悄清成 0
        List<Map<String, Object>> flags = jdbc.queryForList("select id, must_change_pwd from sys_user");
        jdbc.execute("alter table sys_user drop column must_change_pwd");
        try {
            assertEquals(0, oneLong(columnExists));
            schemaMigrator.run();
            assertEquals(1, oneLong(columnExists), "迁移应当补出缺失的列");

            schemaMigrator.run(); // 幂等：再跑一次不报错也不重复加列
            assertEquals(1, oneLong(columnExists));
        } finally {
            schemaMigrator.run(); // 无论成败都把列补回去，不影响其它用例
            for (Map<String, Object> flag : flags) {
                jdbc.update("update sys_user set must_change_pwd = ? where id = ?",
                        flag.get("must_change_pwd"), flag.get("id"));
            }
        }
    }

    @Test
    void seedDataIsIdempotent() {
        String menus = "select count(*) from sys_menu";
        String roleMenus = "select count(*) from sys_role_menu where role_id = 1";
        String users = "select count(*) from sys_user";
        String roles = "select count(*) from sys_role";

        long menusBefore = oneLong(menus);
        long roleMenusBefore = oneLong(roleMenus);
        dataSeeder.run(); // 启动时已经跑过一次：这里相当于再启动一次
        dataSeeder.run();

        assertEquals(menusBefore, oneLong(menus));
        assertEquals(roleMenusBefore, oneLong(roleMenus));
        assertEquals(1, oneLong(users + " where id = 1"), "内置管理员不会被重复创建");
        assertEquals(1, oneLong(roles + " where code = 'super_admin'"));
        assertEquals(menusBefore, oneLong(roleMenus), "super_admin 绑定了全部菜单");
    }

    @Test
    void seededAdminMustChangeTheSeedPasswordOnFirstLogin() {
        String hash = jdbc.queryForObject("select password_hash from sys_user where id = 1", String.class);

        assertTrue(new BCryptPasswordEncoder().matches("123456", hash));
        assertEquals(1, oneLong("select must_change_pwd from sys_user where id = 1"));
        assertEquals(1, oneLong("select count(*) from sys_user_role where user_id = 1 and role_id = 1"));
        assertEquals(0, oneLong("select count(*) from sys_login_guard "
                + "where guard_key = 'admin:admin' and locked_until is not null"), "种子账号不应处于锁定状态");
    }
}
