package com.iambase.it;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RBAC 端到端：角色绑定 → 用户的权限点 / 动态菜单 / 接口鉴权 / 授权守卫 / 审计留痕。
 * 覆盖到的真实 SQL：selectPermsByUserId、selectMenusByUserId、selectRoleCodesByUserId 的多表 join。
 */
@Transactional
class RbacIntegrationTest extends ApiIntegrationTest {

    /** 种子菜单：系统管理(1) → 用户管理(2) → 用户新增(3) / 用户编辑(4) / 重置密码(6)；角色管理(10) */
    private static final long SYSTEM_DIR = 1L;
    private static final long USER_PAGE = 2L;
    private static final long USER_CREATE = 3L;
    private static final long USER_UPDATE = 4L;
    private static final long USER_RESET = 6L;
    private static final long ROLE_PAGE = 10L;

    /** 建一个只绑定指定菜单的角色，返回 roleId */
    private long limitedRole(String code, long... menuIds) throws Exception {
        List<Long> menuIdList = new java.util.ArrayList<>();
        for (long menuId : menuIds) {
            menuIdList.add(menuId);
        }
        Result created = post("/api/admin/roles", bodyOf("code", code, "name", "运维 " + code), superAdminToken());
        assertEquals(0, created.code(), created.msg());
        long roleId = oneLong("select id from sys_role where code = ?", code);
        Result bound = put("/api/admin/roles/" + roleId + "/menus", bodyOf("menuIds", menuIdList), superAdminToken());
        assertEquals(0, bound.code(), bound.msg());
        return roleId;
    }

    /** 建一个只持「用户管理」页面与「用户新增」按钮的用户，完成首登改密，返回其 access token */
    private String limitedUser(String username, String roleCode) throws Exception {
        long roleId = limitedRole(roleCode, SYSTEM_DIR, USER_PAGE, USER_CREATE);
        Result created = post("/api/admin/users", bodyOf("username", username, "password", "Temp#Pass1",
                "roleIds", List.of(roleId)), superAdminToken());
        assertEquals(0, created.code(), created.msg());
        return activatedToken(username, "Temp#Pass1");
    }

    private static Set<String> setOf(JsonNode array) {
        Set<String> values = new TreeSet<>();
        array.forEach(node -> values.add(node.asText()));
        return values;
    }

    @Test
    void aUserGetsExactlyWhatItsRoleGrants() throws Exception {
        String token = limitedUser("it_ops", "it_ops_role");

        Result me = get("/api/admin/auth/me", token);
        assertEquals(0, me.code(), me.msg());
        assertEquals(Set.of("user:list", "user:create"), setOf(me.data().path("perms")));

        // 动态菜单只有「系统管理 → 用户管理」，按钮不进路由
        Result menus = get("/api/admin/auth/menus", token);
        assertEquals(1, menus.data().size(), String.valueOf(menus.data()));
        JsonNode system = menus.data().get(0);
        assertEquals("1", system.path("id").asText());
        assertEquals(1, system.path("children").size(), String.valueOf(menus.data()));
        assertEquals("2", system.path("children").get(0).path("id").asText());
        assertEquals(0, system.path("children").get(0).path("children").size(), String.valueOf(menus.data()));

        // 接口鉴权：有 user:create，没有 role:list
        Result create = post("/api/admin/users",
                bodyOf("username", "it_child", "password", "Temp#Pass1", "roleIds", List.of()), token);
        assertEquals(0, create.code(), create.msg());
        Result roles = get("/api/admin/roles", token);
        assertEquals(403, roles.httpStatus());
        assertEquals(403, roles.code());

        // 供外部服务用的校验接口与拦截器口径一致
        assertEquals(false, post("/api/permissions/check",
                bodyOf("token", token, "permission", "user:delete"), null).data().path("allowed").asBoolean());
        assertEquals(true, post("/api/permissions/check",
                bodyOf("token", token, "permission", "user:list"), null).data().path("allowed").asBoolean());
    }

    @Test
    void operatorsCannotGrantPrivilegesTheyDoNotHoldThemselves() throws Exception {
        // 操作者持 user:update / user:resetpwd：够得着「分配角色」「重置密码」两个接口，但没有 role:assign
        String admin = superAdminToken();
        long ownRoleId = limitedRole("it_grant_role", SYSTEM_DIR, USER_PAGE, USER_CREATE, USER_UPDATE, USER_RESET);
        assertEquals(0, post("/api/admin/users", bodyOf("username", "it_grant", "password", "Temp#Pass1",
                "roleIds", List.of(ownRoleId)), admin).code());
        String token = activatedToken("it_grant", "Temp#Pass1");
        long selfId = oneLong("select id from sys_user where username = 'it_grant'");
        long biggerRoleId = limitedRole("it_bigger_role", SYSTEM_DIR, USER_PAGE, USER_CREATE, USER_UPDATE, USER_RESET);

        // super_admin 不可外派
        Result grabSuper = put("/api/admin/users/" + selfId + "/roles", bodyOf("roleIds", List.of(1L)), token);
        assertEquals("super_admin 角色只属于内置管理员，不能分配给其他账号", grabSuper.msg());

        // 不能授出超出自己范围的角色——分给自己也不行。先让这个角色比操作者多一项绑定
        rawUpdate("insert into sys_role_menu (role_id, menu_id) values (?, ?)", biggerRoleId, ROLE_PAGE);
        Result escalate = put("/api/admin/users/" + selfId + "/roles",
                bodyOf("roleIds", List.of(ownRoleId, biggerRoleId)), token);
        assertEquals("不能授出自己没有的权限", escalate.msg());

        // 被拦下后原有绑定原样保留（全量替换语义不能留下半截）
        assertEquals(1, oneLong("select count(*) from sys_user_role where user_id = ? and role_id = ?",
                selfId, ownRoleId));

        // 没有 role:assign 的人连分配菜单的接口都进不去
        assertEquals(403, put("/api/admin/roles/" + ownRoleId + "/menus",
                bodyOf("menuIds", List.of(ROLE_PAGE)), token).code());

        // 不能操作权限超出自己的账号（这里是内置管理员）
        Result resetAdmin = put("/api/admin/users/1/password", bodyOf("password", "Temp#Pass1"), token);
        assertEquals(400, resetAdmin.code());
        assertEquals("内置管理员的密码只能由本人修改", resetAdmin.msg());
    }

    @Test
    void everyMutationLeavesAMaskedAuditTrail() throws Exception {
        String token = limitedUser("it_audit", "it_audit_role");

        Result created = post("/api/admin/users", bodyOf("username", "it_child", "password", "Child#Pass1",
                "nickname", "子账号", "roleIds", List.of()), token);
        assertEquals(0, created.code(), created.msg());

        List<Map<String, Object>> rows = jdbc.queryForList(
                "select username, module, action, status, method, uri, ip, detail from sys_audit_log "
                        + "where action = '创建用户' and username = 'it_audit'");
        assertEquals(1, rows.size());
        Map<String, Object> audit = rows.get(0);
        assertEquals("用户管理", audit.get("module"));
        assertEquals(1, audit.get("status"));
        assertEquals("POST", audit.get("method"));
        assertEquals("/api/admin/users", audit.get("uri"));
        assertEquals("127.0.0.1", audit.get("ip"));
        String detail = String.valueOf(audit.get("detail"));
        assertFalse(detail.contains("Child#Pass1"), "审计里出现了明文密码: " + detail);
        assertTrue(detail.contains("\"password\":\"***\""), detail);
        assertTrue(detail.contains("\"nickname\":\"子账号\""), detail);

        // 业务失败也留痕：status 0，详情带 error 前缀（这里是被授权守卫拦下的「造一个 super_admin」）
        Result failed = post("/api/admin/users", bodyOf("username", "it_grab", "password", "Temp#Pass1",
                "nickname", "越权", "roleIds", List.of(1L)), token);
        assertEquals(400, failed.code());
        assertEquals("super_admin 角色只属于内置管理员，不能分配给其他账号", failed.msg());
        assertEquals(0, oneLong("select count(*) from sys_user where username = 'it_grab'"));

        List<Map<String, Object>> failures = jdbc.queryForList(
                "select status, detail from sys_audit_log where username = 'it_audit' and action = '创建用户' "
                        + "and status = 0");
        assertEquals(1, failures.size());
        String failureDetail = String.valueOf(failures.get(0).get("detail"));
        assertTrue(failureDetail.contains("| error: "), failureDetail);
        assertFalse(failureDetail.contains("Temp#Pass1"), failureDetail);
    }

    @Test
    void disablingARoleRevokesEverythingItGranted() throws Exception {
        String token = limitedUser("it_role", "it_role_role");

        rawUpdate("update sys_role set status = 0 where code = 'it_role_role'");

        Result me = get("/api/admin/auth/me", token);
        assertEquals(0, me.code(), "账号本身仍可用");
        assertEquals(0, me.data().path("perms").size(), "停用角色不再贡献权限点");
        assertEquals(0, get("/api/admin/auth/menus", token).data().size());
        assertEquals(403, post("/api/admin/users",
                bodyOf("username", "it_child2", "password", "Temp#Pass1", "roleIds", List.of()), token).code());
        assertEquals(false, post("/api/permissions/check",
                bodyOf("token", token, "permission", "user:list"), null).data().path("allowed").asBoolean());
    }

    @Test
    void disablingOrDeletingAUserTakesEffectOnTheNextRequest() throws Exception {
        String token = limitedUser("it_off", "it_off_role");
        long userId = oneLong("select id from sys_user where username = 'it_off'");

        rawUpdate("update sys_user set status = 0 where id = ?", userId);
        assertEquals(401, get("/api/admin/auth/me", token).httpStatus());
        assertEquals(false, post("/api/permissions/check", bodyOf("token", token), null)
                .data().path("valid").asBoolean());

        rawUpdate("delete from sys_user where id = ?", userId);
        assertEquals(401, get("/api/admin/auth/me", token).httpStatus());
        assertEquals("用户不存在", post("/api/permissions/check", bodyOf("token", token), null)
                .data().path("reason").asText());
    }

    @Test
    void theTwoIdentityDomainsStayApartEndToEnd() throws Exception {
        String adminToken = superAdminToken();
        long memberId = insertMember("13900001001", "M#Pass123");
        Result memberLogin = post("/api/member/auth/login/password",
                bodyOf("identifier", "13900001001", "password", "M#Pass123"), null);
        assertEquals(0, memberLogin.code(), memberLogin.msg());
        String memberToken = memberLogin.text("accessToken");

        assertEquals(401, get("/api/admin/users", memberToken).httpStatus());
        assertEquals(401, get("/api/member/auth/me", adminToken).httpStatus());
        assertEquals(0, get("/api/member/auth/me", memberToken).code());
        assertEquals(0, get("/api/admin/auth/me", adminToken).code());

        // 两域是两张表、两套 id：同一数字在两边互不相干
        assertEquals(1, oneLong("select count(*) from member_user where id = ?", memberId));
        assertEquals(0, oneLong("select count(*) from sys_user where id = ?", memberId));
        assertEquals(1, oneLong("select count(*) from sys_user where id = 1"));
        assertEquals(0, oneLong("select count(*) from member_user where id = 1"));
    }
}
