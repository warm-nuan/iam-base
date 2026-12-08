package com.iambase.modules.system.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.iambase.modules.member.entity.MemberAuth;
import com.iambase.modules.member.entity.MemberLoginLog;
import com.iambase.modules.member.entity.MemberUser;
import com.iambase.common.BizException;
import com.iambase.modules.member.controller.MemberAdminController;
import com.iambase.modules.member.service.MemberMgmtService;
import com.iambase.modules.system.entity.SysAuditLog;
import com.iambase.modules.system.entity.SysLoginLog;
import com.iambase.modules.system.entity.SysMenu;
import com.iambase.modules.system.entity.SysRole;
import com.iambase.modules.system.entity.SysUser;
import com.iambase.modules.system.service.SysLogService;
import com.iambase.modules.system.service.SysMenuService;
import com.iambase.modules.system.service.SysRoleService;
import com.iambase.modules.system.service.SysUserService;
import com.iambase.security.AuthContext;
import com.iambase.security.Domain;
import com.iambase.testutil.ControllerTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 管理端的增删改查类控制器：入参校验在到达服务层之前拦住非法值，
 * 服务调用一律带上当前登录者（授权守卫要用它判断操作者）。
 */
@ExtendWith(MockitoExtension.class)
class AdminCrudControllersTest {

    @Mock
    private SysUserService userService;
    @Mock
    private SysRoleService roleService;
    @Mock
    private SysMenuService menuService;
    @Mock
    private SysLogService logService;
    @Mock
    private MemberMgmtService mgmtService;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = ControllerTestSupport.mockMvc(
                new SysUserController(userService),
                new SysRoleController(roleService),
                new SysMenuController(menuService),
                new SysLogController(logService),
                new MemberAdminController(mgmtService));
        AuthContext.set(new AuthContext.Principal(2L, "ops", Domain.ADMIN, Set.of("user:list")));
    }

    @AfterEach
    void cleanUp() {
        AuthContext.clear();
    }

    private static <T> Page<T> page(long total, T record) {
        Page<T> page = new Page<>(1, 10, total);
        page.setRecords(List.of(record));
        return page;
    }

    private void assertRejected(String method, String path, String body, String messagePart) throws Exception {
        var request = switch (method) {
            case "POST" -> post(path);
            case "PUT" -> put(path);
            default -> delete(path);
        };
        mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.msg").value(containsString(messagePart)));
    }

    // ────────────────────────── 用户 ──────────────────────────

    @Test
    void userCreateMapsTheBodyAndTheOperator() throws Exception {
        mvc.perform(post("/api/admin/users").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"ops\",\"password\":\"New#Pass1\",\"nickname\":\"运维\","
                                + "\"email\":\"ops@example.com\",\"phone\":\"13812345678\",\"roleIds\":[5,7]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        verify(userService).create("ops", "New#Pass1", "运维", "ops@example.com", "13812345678", List.of(5L, 7L), 2L);
    }

    @Test
    void userCreateRejectsInvalidInputBeforeTheService() throws Exception {
        assertRejected("POST", "/api/admin/users",
                "{\"username\":\"ab\",\"password\":\"New#Pass1\"}", "3-32位字母数字下划线");
        assertRejected("POST", "/api/admin/users",
                "{\"username\":\"运维账号\",\"password\":\"New#Pass1\"}", "3-32位字母数字下划线");
        assertRejected("POST", "/api/admin/users",
                "{\"username\":\"ops\",\"password\":\"abcdefgh\"}", "密码需8-32位");
        assertRejected("POST", "/api/admin/users",
                "{\"username\":\"ops\",\"password\":\"New#Pass1\",\"email\":\"ops\"}", "email 邮箱格式不正确");
        assertRejected("POST", "/api/admin/users",
                "{\"username\":\"ops\",\"password\":\"New#Pass1\",\"phone\":\"23812345678\"}", "phone 手机号格式不正确");
        assertRejected("POST", "/api/admin/users",
                "{\"username\":\"ops\",\"password\":\"New#Pass1\",\"nickname\":\"" + "n".repeat(65) + "\"}", "昵称最长64字符");
        assertRejected("POST", "/api/admin/users",
                "{\"password\":\"New#Pass1\"}", "username");

        verify(userService, never()).create(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void userUpdateAndResetValidateShapeAndPassTheOperator() throws Exception {
        assertRejected("PUT", "/api/admin/users", "{\"nickname\":\"x\"}", "id");
        assertRejected("PUT", "/api/admin/users", "{\"id\":5,\"status\":2}", "状态只能是 0 或 1");

        mvc.perform(put("/api/admin/users").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":5,\"status\":0}"))
                .andExpect(jsonPath("$.code").value(0));
        verify(userService).update(5L, null, null, null, 0, 2L);

        assertRejected("PUT", "/api/admin/users/5/password", "{\"password\":\"weakpass\"}", "密码需8-32位");
        mvc.perform(put("/api/admin/users/5/password").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"Temp#Pass1\"}"))
                .andExpect(jsonPath("$.code").value(0));
        verify(userService).resetPassword(5L, "Temp#Pass1", 2L);
    }

    @Test
    void userRoleAssignmentNeedsAnExplicitList() throws Exception {
        // roleIds 为 null 会被 @NotNull 拦下：漏传字段不等于「清空全部角色」
        assertRejected("PUT", "/api/admin/users/5/roles", "{}", "roleIds");

        mvc.perform(put("/api/admin/users/5/roles").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleIds\":[]}"))
                .andExpect(jsonPath("$.code").value(0));
        verify(userService).assignRoles(5L, List.of(), 2L);
    }

    @Test
    void userUnlockRolesAndDeleteDelegate() throws Exception {
        when(userService.roleIdsOf(5L)).thenReturn(List.of(5L, 7L));

        mvc.perform(put("/api/admin/users/5/unlock")).andExpect(jsonPath("$.code").value(0));
        mvc.perform(get("/api/admin/users/5/roles"))
                .andExpect(jsonPath("$.data[0]").value("5")) // List<Long> 同样按字符串输出
                .andExpect(jsonPath("$.data[1]").value("7"));
        mvc.perform(delete("/api/admin/users/5")).andExpect(jsonPath("$.code").value(0));

        verify(userService).unlock(5L);
        verify(userService).delete(5L, 2L); // 「不能删除当前登录账号」要靠它判断
    }

    @Test
    void userPageAppliesDefaultPagingAndNeverExposesThePasswordHash() throws Exception {
        SysUser ops = new SysUser();
        ops.setId(2128686249549824001L);
        ops.setUsername("ops");
        ops.setNickname("运维");
        ops.setStatus(1);
        ops.setPasswordHash("$2a$10$abcdefghijklmnopqrstuv");
        ops.setCreatedAt(LocalDateTime.of(2026, 12, 7, 8, 59, 58));
        when(userService.page(1, 10, null, null)).thenReturn(page(11, ops));

        mvc.perform(get("/api/admin/users"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(11))                    // long：数字
                .andExpect(jsonPath("$.data.records[0].id").value("2128686249549824001")) // Long：字符串
                .andExpect(jsonPath("$.data.records[0].username").value("ops"))
                .andExpect(jsonPath("$.data.records[0].createdAt").value("2026-12-07 08:59:58"))
                .andExpect(jsonPath("$.data.records[0].passwordHash").doesNotExist());

        mvc.perform(get("/api/admin/users").param("page", "3").param("size", "20")
                        .param("keyword", "op").param("status", "1"))
                .andExpect(status().isOk());
        verify(userService).page(3, 20, "op", 1);
    }

    // ────────────────────────── 角色 ──────────────────────────

    @Test
    void roleEndpointsValidateAndDelegate() throws Exception {
        assertRejected("POST", "/api/admin/roles", "{\"code\":\"Bad Code\",\"name\":\"运维\"}", "2-32位小写字母数字下划线");
        assertRejected("POST", "/api/admin/roles", "{\"code\":\"ops\"}", "name");
        assertRejected("POST", "/api/admin/roles",
                "{\"code\":\"ops\",\"name\":\"运维\",\"status\":2}", "状态只能是 0 或 1");
        assertRejected("POST", "/api/admin/roles",
                "{\"code\":\"ops\",\"name\":\"" + "n".repeat(65) + "\"}", "角色名最长64字符");
        assertRejected("PUT", "/api/admin/roles", "{\"name\":\"运维\"}", "id");
        assertRejected("PUT", "/api/admin/roles/5/menus", "{}", "menuIds");

        verify(roleService, never()).create(any(), any(), any(), any(), any());

        mvc.perform(post("/api/admin/roles").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"ops\",\"name\":\"运维\",\"sort\":3,\"status\":1,\"remark\":\"只读\"}"))
                .andExpect(jsonPath("$.code").value(0));
        mvc.perform(put("/api/admin/roles").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":5,\"name\":\"运维组\"}"))
                .andExpect(jsonPath("$.code").value(0));
        mvc.perform(put("/api/admin/roles/5/menus").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"menuIds\":[2,3]}"))
                .andExpect(jsonPath("$.code").value(0));
        mvc.perform(delete("/api/admin/roles/5")).andExpect(jsonPath("$.code").value(0));

        verify(roleService).create("ops", "运维", 3, 1, "只读");
        verify(roleService).update(5L, "运维组", null, null, null);
        verify(roleService).assignMenus(5L, List.of(2L, 3L), 2L);
        verify(roleService).delete(5L);
    }

    @Test
    void theSuperAdminCodeIsRefusedEvenThoughItMatchesThePattern() throws Exception {
        // 编码本身合法（小写字母数字下划线）：拦住它的是服务层的规则，不是正则
        doThrow(new BizException("角色编码已存在", "role.duplicateCode"))
                .when(roleService).create(eq("super_admin"), any(), any(), any(), any());

        mvc.perform(post("/api/admin/roles").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"super_admin\",\"name\":\"冒牌超管\"}"))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.msg").value("角色编码已存在"));
    }

    @Test
    void roleListAndDropdownDelegate() throws Exception {
        SysRole ops = new SysRole();
        ops.setId(5L);
        ops.setCode("ops");
        ops.setName("运维");
        when(roleService.page(1, 10, null)).thenReturn(page(1, ops));
        when(roleService.listAll()).thenReturn(List.of(ops));
        when(roleService.menuIdsOf(5L)).thenReturn(List.of(2L));

        mvc.perform(get("/api/admin/roles"))
                .andExpect(jsonPath("$.data.records[0].id").value("5"))
                .andExpect(jsonPath("$.data.total").value(1));
        mvc.perform(get("/api/admin/roles/all"))
                .andExpect(jsonPath("$.data[0].code").value("ops"));
        mvc.perform(get("/api/admin/roles/5/menus"))
                .andExpect(jsonPath("$.data[0]").value("2"));
    }

    // ────────────────────────── 菜单 ──────────────────────────

    @Test
    void menuCreateFillsDefaultsAndDelegates() throws Exception {
        mvc.perform(post("/api/admin/menus").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"新页面\",\"menuType\":2,\"path\":\"/x\"}"))
                .andExpect(jsonPath("$.code").value(0));

        ArgumentCaptor<SysMenu> menu = ArgumentCaptor.forClass(SysMenu.class);
        verify(menuService).create(menu.capture());
        // 未填的字段取默认值：挂在根上、可见、启用
        assertEquals(0L, menu.getValue().getParentId());
        assertEquals("", menu.getValue().getComponent());
        assertEquals("", menu.getValue().getPerms());
        assertEquals("", menu.getValue().getIcon());
        assertEquals(0, menu.getValue().getSort());
        assertEquals(1, menu.getValue().getVisible());
        assertEquals(1, menu.getValue().getStatus());
        assertEquals("/x", menu.getValue().getPath());
    }

    @Test
    void menuInputIsValidated() throws Exception {
        assertRejected("POST", "/api/admin/menus", "{\"menuType\":2,\"path\":\"/x\"}", "name");
        assertRejected("POST", "/api/admin/menus", "{\"name\":\"x\",\"menuType\":4}", "菜单类型只能是 1/2/3");
        assertRejected("POST", "/api/admin/menus", "{\"name\":\"x\"}", "menuType");
        assertRejected("POST", "/api/admin/menus",
                "{\"name\":\"x\",\"menuType\":2,\"path\":\"" + "/p".repeat(128) + "\"}", "路由地址最长255字符");
        assertRejected("POST", "/api/admin/menus",
                "{\"name\":\"x\",\"menuType\":3,\"perms\":\"" + "p".repeat(129) + "\"}", "权限标识最长128字符");
        assertRejected("POST", "/api/admin/menus", "{\"name\":\"x\",\"menuType\":1,\"visible\":2}", "只能是 0 或 1");
        assertRejected("POST", "/api/admin/menus", "{\"name\":\"x\",\"menuType\":1,\"status\":-1}", "只能是 0 或 1");

        verify(menuService, never()).create(any());
    }

    @Test
    void menuUpdateNeedsAnIdAndCarriesTheOperator() throws Exception {
        mvc.perform(put("/api/admin/menus").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"x\",\"menuType\":2,\"path\":\"/x\"}"))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.msg").value("更新菜单必须携带 id"));

        mvc.perform(put("/api/admin/menus").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":20,\"name\":\"用户管理\",\"menuType\":2,\"path\":\"/system/user\","
                                + "\"component\":\"system/user/index\",\"perms\":\"user:list\",\"sort\":2}"))
                .andExpect(jsonPath("$.code").value(0));

        ArgumentCaptor<SysMenu> menu = ArgumentCaptor.forClass(SysMenu.class);
        verify(menuService).update(menu.capture(), eq(2L)); // 非超管不能把权限标识改成自己没有的
        assertEquals(20L, menu.getValue().getId());
        assertEquals(0L, menu.getValue().getParentId());
        assertEquals("user:list", menu.getValue().getPerms());
        assertEquals(1, menu.getValue().getStatus());
    }

    @Test
    void menuTreeAndDeleteDelegate() throws Exception {
        SysMenuService.MenuNode root = new SysMenuService.MenuNode(1L, 0L, "系统管理", 1, "/system", "", "",
                "Setting", 100, 1, List.of());
        when(menuService.fullTree()).thenReturn(List.of(root));

        mvc.perform(get("/api/admin/menus"))
                .andExpect(jsonPath("$.data[0].id").value("1"))
                .andExpect(jsonPath("$.data[0].name").value("系统管理"))
                .andExpect(jsonPath("$.data[0].children").isEmpty());
        mvc.perform(delete("/api/admin/menus/20")).andExpect(jsonPath("$.code").value(0));

        verify(menuService).delete(20L);
    }

    // ────────────────────────── 日志 ──────────────────────────

    @Test
    void logQueriesApplyDefaultPagingAndFilters() throws Exception {
        SysAuditLog audit = new SysAuditLog();
        audit.setId(7L);
        audit.setUsername("ops");
        audit.setModule("用户管理");
        audit.setStatus(1);
        SysLoginLog login = new SysLoginLog();
        login.setId(8L);
        login.setUsername("ops");
        login.setSuccess(0);
        login.setCreatedAt(LocalDateTime.of(2026, 12, 7, 8, 59, 58));
        when(logService.auditPage(1, 10, null, null, null)).thenReturn(page(1, audit));
        when(logService.loginPage(1, 10, null, 1)).thenReturn(page(1, login));

        mvc.perform(get("/api/admin/logs/audit"))
                .andExpect(jsonPath("$.data.records[0].id").value("7"))
                .andExpect(jsonPath("$.data.records[0].module").value("用户管理"));
        mvc.perform(get("/api/admin/logs/audit").param("page", "2").param("size", "50")
                        .param("username", "op").param("module", "用户").param("status", "0"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/admin/logs/login").param("success", "1"))
                .andExpect(jsonPath("$.data.records[0].createdAt").value("2026-12-07 08:59:58"));

        verify(logService).auditPage(2, 50, "op", "用户", 0);
        verify(logService).loginPage(1, 10, null, 1);
    }

    // ────────────────────────── 会员管理 ──────────────────────────

    @Test
    void memberManagementValidatesStatusAndPassword() throws Exception {
        assertRejected("PUT", "/api/admin/members/9/status", "{}", "status");
        assertRejected("PUT", "/api/admin/members/9/status", "{\"status\":2}", "状态只能是 0 或 1");
        assertRejected("PUT", "/api/admin/members/9/password", "{\"password\":\"12345\"}", "密码长度6-32位");
        assertRejected("PUT", "/api/admin/members/9/password", "{\"password\":\"" + "p".repeat(33) + "\"}", "密码长度6-32位");

        verify(mgmtService, never()).updateStatus(any(), any());
        verify(mgmtService, never()).resetPassword(any(), any());
    }

    @Test
    void memberManagementDelegates() throws Exception {
        MemberUser member = new MemberUser();
        member.setId(9L);
        member.setNickname("小明");
        member.setCreatedAt(LocalDateTime.of(2026, 12, 7, 8, 59, 58));
        MemberAuth auth = new MemberAuth();
        auth.setId(3L);
        auth.setIdentityType("phone");
        auth.setCredential("$2a$10$abcdefghijklmnopqrstuv");
        MemberLoginLog loginLog = new MemberLoginLog();
        loginLog.setId(4L);
        loginLog.setSuccess(1);
        when(mgmtService.page(1, 10, null, null, null)).thenReturn(page(1, member));
        when(mgmtService.authsOf(9L)).thenReturn(List.of(auth));
        when(mgmtService.loginLogs(9L, 1, 10)).thenReturn(page(1, loginLog));

        mvc.perform(get("/api/admin/members"))
                .andExpect(jsonPath("$.data.records[0].id").value("9"))
                .andExpect(jsonPath("$.data.records[0].createdAt").value("2026-12-07 08:59:58"));
        mvc.perform(put("/api/admin/members/9/status").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":0}")).andExpect(jsonPath("$.code").value(0));
        mvc.perform(put("/api/admin/members/9/password").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"pw123456\"}")).andExpect(jsonPath("$.code").value(0));
        mvc.perform(put("/api/admin/members/9/unlock")).andExpect(jsonPath("$.code").value(0));
        mvc.perform(get("/api/admin/members/9/auths"))
                .andExpect(jsonPath("$.data[0].identityType").value("phone"))
                .andExpect(jsonPath("$.data[0].credential").doesNotExist());
        mvc.perform(delete("/api/admin/members/9/auths/3")).andExpect(jsonPath("$.code").value(0));
        mvc.perform(get("/api/admin/members/9/logs"))
                .andExpect(jsonPath("$.data.records[0].success").value(1));

        verify(mgmtService).updateStatus(9L, 0);
        verify(mgmtService).resetPassword(9L, "pw123456");
        verify(mgmtService).unlock(9L);
        verify(mgmtService).unbindAuth(9L, 3L);
    }
}
