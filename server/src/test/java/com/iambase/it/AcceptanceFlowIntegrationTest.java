package com.iambase.it;

import com.fasterxml.jackson.databind.JsonNode;
import com.iambase.common.ApiCodes;
import com.iambase.modules.system.service.SysUserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AGENTS.md 规定的最低验收流程：管理员登录 → 用 token 取动态菜单 → 用 token 调权限校验。
 * 全程走真实的 MySQL、拦截器、种子数据；事务在用例结束时回滚，种子账号不会被改动。
 */
@Transactional
class AcceptanceFlowIntegrationTest extends ApiIntegrationTest {

    private static final String CAPTCHA_IP = "it-acceptance";
    private static final String NEW_PASSWORD = "Brand#New1";

    @Autowired
    private SysUserService userService;

    @Test
    void adminLoginThenMenusThenPermissionCheck() throws Exception {
        Result login = login("admin", SEED_PASSWORD, null);

        assertEquals(200, login.httpStatus());
        assertEquals(0, login.code(), login.msg());
        assertFalse(login.text("accessToken").isBlank());
        assertFalse(login.text("refreshToken").isBlank());
        assertTrue(login.data().path("mustChangePassword").asBoolean(), "种子密码由系统发放：首登必须提示改密");
        String token = login.text("accessToken");

        Result menus = get("/api/admin/auth/menus", token);
        assertEquals(0, menus.code(), menus.msg());
        assertTrue(menus.data().isArray() && menus.data().size() > 0, "动态菜单不能为空");
        List<String> paths = new ArrayList<>();
        collectPaths(menus.data(), paths);
        assertTrue(paths.contains("/dashboard") && paths.contains("/system/user"), String.valueOf(paths));
        assertTrue(menus.data().get(0).path("id").isTextual(), "菜单 id 按字符串输出，避免前端精度丢失");

        Result check = post("/api/permissions/check", bodyOf("token", token), null);
        assertEquals(0, check.code());
        assertTrue(check.data().path("valid").asBoolean());
        assertEquals("admin", check.text("domain"));
        assertEquals("1", check.text("userId"));
        assertTrue(check.data().path("allowed").asBoolean());

        Result withPermission = post("/api/permissions/check",
                bodyOf("token", token, "permission", "user:list"), null);
        assertTrue(withPermission.data().path("allowed").asBoolean(), "内置管理员是 super_admin");
    }

    private static void collectPaths(JsonNode nodes, List<String> paths) {
        for (JsonNode node : nodes) {
            paths.add(node.path("path").asText());
            collectPaths(node.path("children"), paths);
        }
    }

    @Test
    void seededAdminIsConfinedToThePasswordChangeFlowUntilThePasswordIsChanged() throws Exception {
        Result login = login("admin", SEED_PASSWORD, null);
        String seedToken = login.text("accessToken");

        // 其余管理端接口一律 4003（HTTP 层落 403）
        Result users = get("/api/admin/users", seedToken);
        assertEquals(403, users.httpStatus());
        assertEquals(ApiCodes.PASSWORD_CHANGE_REQUIRED, users.code());

        // 改密流程自身可用
        assertEquals(0, get("/api/admin/auth/me", seedToken).code());
        assertEquals(0, get("/api/admin/auth/menus", seedToken).code());

        Result change = put("/api/admin/auth/password",
                bodyOf("oldPassword", SEED_PASSWORD, "newPassword", NEW_PASSWORD), seedToken);
        assertEquals(0, change.code(), change.msg());
        String freshToken = change.text("accessToken");
        assertFalse(freshToken.isBlank());

        // 改密 = token_version + 1：改密前签发的 access token 立即失效
        Result stale = get("/api/admin/auth/me", seedToken);
        assertEquals(401, stale.httpStatus());
        assertEquals(401, stale.code());

        Result me = get("/api/admin/auth/me", freshToken);
        assertEquals(0, me.code());
        assertFalse(me.data().path("mustChangePassword").asBoolean(), "本人改密后标记清除");
        assertTrue(me.data().path("perms").isArray() && "*".equals(me.data().path("perms").get(0).asText()));

        assertEquals(0, get("/api/admin/users", freshToken).code());
    }

    @Test
    void profileUpdatesOnlyContactFields() throws Exception {
        String token = superAdminToken();

        Result profile = put("/api/admin/auth/profile",
                bodyOf("nickname", "超管", "email", "admin@example.com", "phone", "13812345678"), token);
        assertEquals(0, profile.code(), profile.msg());

        Result me = get("/api/admin/auth/me", token);
        assertEquals("超管", me.text("nickname"));
        assertEquals("admin@example.com", me.text("email"));
        assertEquals("13812345678", me.text("phone"));
        assertEquals("admin", me.text("username"), "用户名不在此入口的可达范围");
        assertTrue(me.data().get("passwordHash") == null, "口令哈希不随任何接口下发");
    }

    @Test
    void failedLoginsEscalateToCaptchaThenLockoutAndUnlockRecovers() throws Exception {
        // 第 1 次密码错误：普通业务失败
        Result first = login("admin", "wrong-password", null);
        assertEquals(400, first.code(), first.msg());

        // 第 2 次必须带滑块
        Result noCaptcha = login("admin", "wrong-password", null);
        assertEquals(ApiCodes.CAPTCHA_REQUIRED, noCaptcha.code());

        // 带上滑块继续错：第 2–5 次计数，第 6 次锁定
        for (int attempt = 2; attempt <= 5; attempt++) {
            Result failed = login("admin", "wrong-password", solvedCaptcha(CAPTCHA_IP));
            assertEquals(400, failed.code(), "attempt " + attempt + ": " + failed.msg());
        }
        Result sixth = login("admin", "wrong-password", solvedCaptcha(CAPTCHA_IP));
        assertEquals(ApiCodes.ACCOUNT_LOCKED, sixth.code(), sixth.msg());

        // 已锁定：密码对了也不行，且不再要求滑块
        Result locked = login("admin", SEED_PASSWORD, null);
        assertEquals(ApiCodes.ACCOUNT_LOCKED, locked.code());

        // 计数与锁定持久化在 sys_login_guard（INSERT … ON DUPLICATE KEY 的真实 SQL）
        assertEquals(6, oneLong("select fail_count from sys_login_guard where guard_key = ?", "admin:admin"));
        assertEquals(1, oneLong("select count(*) from sys_login_guard where guard_key = ? and locked_until > now()",
                "admin:admin"));
        // 每次尝试都留痕，失败也保留用户名与 IP
        assertEquals(8, oneLong("select count(*) from sys_login_log where username = 'admin' and success = 0"));
        assertEquals(0, oneLong("select count(*) from sys_login_log where username = 'admin' and success = 1"));

        // 管理端解锁 → 清空计数 → 立即可登录
        userService.unlock(1L);
        assertEquals(0, oneLong("select count(*) from sys_login_guard where guard_key = ?", "admin:admin"));
        assertEquals(0, login("admin", SEED_PASSWORD, null).code());
        assertEquals(1, oneLong("select count(*) from sys_login_log where username = 'admin' and success = 1"));
    }

    @Test
    void builtInAdminCannotBeDeletedDisabledOrResetByAnyone() throws Exception {
        String token = superAdminToken();

        assertEquals("内置管理员不允许删除", msgOf(delete("/api/admin/users/1", token)));
        assertEquals("内置管理员不允许禁用", msgOf(put("/api/admin/users", bodyOf("id", 1, "status", 0), token)));
        assertEquals("内置管理员的密码只能由本人修改",
                msgOf(put("/api/admin/users/1/password", bodyOf("password", "Temp#Pass1"), token)));
    }

    private String msgOf(Result result) {
        assertEquals(400, result.code());
        return result.msg();
    }

    @Test
    void refreshRotatesAndTheOldRefreshTokenCannotBeReplayed() throws Exception {
        Result login = login("admin", SEED_PASSWORD, null);
        String refresh = login.text("refreshToken");

        Result refreshed = post("/api/admin/auth/refresh", bodyOf("refreshToken", refresh));
        assertEquals(0, refreshed.code(), refreshed.msg());
        assertFalse(refreshed.text("refreshToken").isBlank());
        assertNotEquals(refresh, refreshed.text("refreshToken"), "refresh token 用一次即轮换");

        Result replay = post("/api/admin/auth/refresh", bodyOf("refreshToken", refresh));
        assertEquals(401, replay.code());
        assertEquals("refresh token 无效", replay.msg());
    }
}
