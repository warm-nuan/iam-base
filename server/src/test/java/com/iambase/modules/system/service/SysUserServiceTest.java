package com.iambase.modules.system.service;

import com.iambase.common.ApiCodes;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.iambase.common.BizException;
import com.iambase.config.IamProperties;
import com.iambase.modules.captcha.SlideCaptchaService;
import com.iambase.modules.system.entity.SysLoginLog;
import com.iambase.modules.system.entity.SysUser;
import com.iambase.modules.system.entity.SysUserRole;
import com.iambase.modules.system.mapper.SysLoginLogMapper;
import com.iambase.modules.system.mapper.SysUserMapper;
import com.iambase.modules.system.mapper.SysUserRoleMapper;
import com.iambase.security.Domain;
import com.iambase.security.LoginGuardService;
import com.iambase.security.PrivilegeGuard;
import com.iambase.security.TokenService;
import com.iambase.testutil.TestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 管理员的增删改、内置账号保护、登录防护链路。
 * （个人信息自维护与强改密策略见 {@link SysUserServiceProfileTest}。）
 */
@ExtendWith(MockitoExtension.class)
class SysUserServiceTest {

    private static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder();
    private static final SlideCaptchaService.Attempt CAPTCHA =
            new SlideCaptchaService.Attempt("captcha-id", 120, 400L);

    @Mock
    private SysUserMapper userMapper;
    @Mock
    private SysUserRoleMapper userRoleMapper;
    @Mock
    private SysLoginLogMapper loginLogMapper;
    @Mock
    private TokenService tokenService;
    @Mock
    private LoginGuardService loginGuard;
    @Mock
    private PrivilegeGuard privilegeGuard;

    @Captor
    private ArgumentCaptor<SysUser> userCaptor;
    @Captor
    private ArgumentCaptor<SysLoginLog> logCaptor;
    @Captor
    private ArgumentCaptor<SysUserRole> roleCaptor;

    private SysUserService service;

    @BeforeEach
    void setUp() {
        service = new SysUserService(userMapper, userRoleMapper, loginLogMapper,
                tokenService, loginGuard, privilegeGuard, new IamProperties());
    }

    private static String keyOf(org.junit.jupiter.api.function.Executable call) {
        return assertThrows(BizException.class, call).getMsgKey();
    }

    private static SysUser user(long id, String username, int status, String rawPassword) {
        SysUser user = new SysUser();
        user.setId(id);
        user.setUsername(username);
        user.setNickname(username);
        user.setPasswordHash(ENCODER.encode(rawPassword));
        user.setStatus(status);
        user.setTokenVersion(0);
        user.setMustChangePwd(0);
        return user;
    }

    private SysLoginLog insertedLoginLog() {
        verify(loginLogMapper).insert(logCaptor.capture());
        return logCaptor.getValue();
    }

    // ────────────────────────── 创建 ──────────────────────────

    @Test
    void createRejectsDuplicateUsername() {
        when(userMapper.selectCount(any())).thenReturn(1L);

        assertEquals("user.duplicateUsername", keyOf(
                () -> service.create("ops", "New#Pass1", null, null, null, List.of(), 9L)));

        verify(userMapper, never()).insert(any(SysUser.class));
        verify(userRoleMapper, never()).delete(any());
    }

    @Test
    void createVetoesTheRolesBeforeAnythingIsWritten() {
        // 只持 user:create 的人不能顺手造一个 super_admin；守卫在 insert 之前，不留半截用户
        doThrow(new BizException("super_admin 角色只属于内置管理员，不能分配给其他账号", "role.superNotAssignable"))
                .when(privilegeGuard).checkUserRoles(null, List.of(1L), 9L);

        assertEquals("role.superNotAssignable", keyOf(
                () -> service.create("ops", "New#Pass1", null, null, null, List.of(1L), 9L)));

        verify(userMapper, never()).selectCount(any());
        verify(userMapper, never()).insert(any(SysUser.class));
        verify(userRoleMapper, never()).delete(any());
        verify(userRoleMapper, never()).insert(any(SysUserRole.class));
    }

    @Test
    void createHashesPasswordAndArmsForcedChange() {
        service.create("ops", "New#Pass1", null, null, null, List.of(5L, 7L), 9L);

        verify(privilegeGuard).checkUserRoles(null, List.of(5L, 7L), 9L);
        verify(userMapper).insert(userCaptor.capture());
        SysUser user = userCaptor.getValue();
        assertEquals("ops", user.getUsername());
        assertTrue(ENCODER.matches("New#Pass1", user.getPasswordHash()));
        assertNotEquals("New#Pass1", user.getPasswordHash(), "不得以明文落库");
        assertEquals("ops", user.getNickname(), "未填昵称时默认取用户名");
        assertEquals("", user.getEmail());
        assertEquals("", user.getPhone());
        assertEquals(1, user.getStatus());
        assertEquals(0, user.getTokenVersion());
        assertEquals(1, user.getMustChangePwd(), "管理员发放的初始密码：首登强制修改");

        verify(userRoleMapper).delete(any());
        verify(userRoleMapper, times(2)).insert(roleCaptor.capture());
        assertEquals(List.of(5L, 7L), roleCaptor.getAllValues().stream().map(SysUserRole::getRoleId).toList());
    }

    @Test
    void createKeepsProvidedProfileFields() {
        service.create("ops", "New#Pass1", "运维", "ops@example.com", "+8613800138000", null, 9L);

        verify(userMapper).insert(userCaptor.capture());
        assertEquals("运维", userCaptor.getValue().getNickname());
        assertEquals("ops@example.com", userCaptor.getValue().getEmail());
        assertEquals("+8613800138000", userCaptor.getValue().getPhone());
        verify(userRoleMapper, never()).insert(any(SysUserRole.class)); // 未选角色：只清空绑定
    }

    // ────────────────────────── 编辑 / 状态 ──────────────────────────

    @Test
    void builtinAdminCannotBeDisabled() {
        when(userMapper.selectById(1L)).thenReturn(user(1L, "admin", 1, "x"));

        assertEquals("user.builtinNoDisable", keyOf(() -> service.update(1L, null, null, null, 0, 9L)));

        verify(userMapper, never()).updateById(any(SysUser.class));
        verify(tokenService, never()).revokeAllRefreshTokens(any(), anyLong());
    }

    @Test
    void statusOutsideZeroAndOneIsRejected() {
        when(userMapper.selectById(2L)).thenReturn(user(2L, "ops", 1, "x"));

        assertEquals("user.badStatus", keyOf(() -> service.update(2L, null, null, null, 2, 9L)));

        verify(userMapper, never()).updateById(any(SysUser.class));
    }

    @Test
    void disablingAUserRevokesAllTheirSessions() {
        when(userMapper.selectById(2L)).thenReturn(user(2L, "ops", 1, "x"));

        service.update(2L, "运维", "ops@example.com", "13812345678", 0, 9L);

        verify(privilegeGuard).checkTargetUser(2L, 9L);
        verify(userMapper).updateById(userCaptor.capture());
        SysUser updated = userCaptor.getValue();
        assertEquals(0, updated.getStatus());
        assertEquals("运维", updated.getNickname());
        assertEquals("ops@example.com", updated.getEmail());
        assertEquals("13812345678", updated.getPhone());
        verify(tokenService).revokeAllRefreshTokens(Domain.ADMIN, 2L);
    }

    @Test
    void enablingAUserKeepsExistingSessions() {
        SysUser user = user(2L, "ops", 0, "x");
        when(userMapper.selectById(2L)).thenReturn(user);

        service.update(2L, null, null, null, 1, 9L);

        verify(userMapper).updateById(user);
        assertEquals(1, user.getStatus());
        verify(tokenService, never()).revokeAllRefreshTokens(any(), anyLong());
    }

    @Test
    void omittedFieldsAreLeftUntouched() {
        SysUser user = user(2L, "ops", 1, "x");
        user.setNickname("原昵称");
        user.setEmail("keep@example.com");
        when(userMapper.selectById(2L)).thenReturn(user);

        service.update(2L, "新昵称", null, null, null, 9L);

        assertEquals("新昵称", user.getNickname());
        assertEquals("keep@example.com", user.getEmail());
        assertEquals(1, user.getStatus());
    }

    @Test
    void updatingAnUnknownUserFailsBeforeAnyWrite() {
        when(userMapper.selectById(9L)).thenReturn(null);

        assertEquals("user.notFound", keyOf(() -> service.update(9L, "x", null, null, null, 9L)));
        assertEquals("user.notFound", keyOf(() -> service.updateOwnProfile(9L, "x", null, null)));

        verify(userMapper, never()).updateById(any(SysUser.class));
    }

    // ────────────────────────── 操作他人账号的边界 ──────────────────────────

    @Test
    void operatorsCannotTouchAccountsWithPrivilegesBeyondTheirOwn() {
        SysUser boss = user(3L, "boss", 1, "Old#Pass1");
        when(userMapper.selectById(3L)).thenReturn(boss);
        doThrow(new BizException("不能操作权限超出自己的账号", "user.targetBeyondOwn"))
                .when(privilegeGuard).checkTargetUser(3L, 9L);

        // 改资料 / 启停 / 重置密码 / 删除：对上级权限账号而言都等同于接管或干掉它
        assertEquals("user.targetBeyondOwn", keyOf(() -> service.update(3L, "x", null, null, 0, 9L)));
        assertEquals("user.targetBeyondOwn", keyOf(() -> service.resetPassword(3L, "Temp#Pass1", 9L)));
        assertEquals("user.targetBeyondOwn", keyOf(() -> service.delete(3L, 9L)));

        verify(userMapper, never()).updateById(any(SysUser.class));
        verify(userMapper, never()).deleteById(any(Long.class));
        verify(tokenService, never()).revokeAllRefreshTokens(any(), anyLong());
    }

    // ────────────────────────── 重置密码 / 解锁 ──────────────────────────

    @Test
    void resetPasswordBumpsTokenVersionAndClearsLockout() {
        SysUser user = user(2L, "ops", 1, "Old#Pass1");
        user.setTokenVersion(4);
        user.setMustChangePwd(0);
        when(userMapper.selectById(2L)).thenReturn(user);

        service.resetPassword(2L, "Temp#Pass1", 9L);

        verify(privilegeGuard).checkTargetUser(2L, 9L);
        verify(userMapper).updateById(user);
        assertTrue(ENCODER.matches("Temp#Pass1", user.getPasswordHash()));
        assertEquals(5, user.getTokenVersion(), "旧 access token 靠 token_version 失效");
        assertEquals(1, user.getMustChangePwd(), "重置出的密码是他人发放的：重新武装强改");
        verify(tokenService).revokeAllRefreshTokens(Domain.ADMIN, 2L);
        verify(loginGuard).clear("admin:ops");
    }

    @Test
    void builtinAdminPasswordCannotBeResetByAnyone() {
        // 重置密码 = 接管账号：内置 admin 的密码只能走本人改密接口
        when(userMapper.selectById(1L)).thenReturn(user(1L, "admin", 1, "x"));

        assertEquals("user.builtinNoReset", keyOf(() -> service.resetPassword(1L, "Temp#Pass1", 9L)));

        verify(privilegeGuard, never()).checkTargetUser(any(), any());
        verify(userMapper, never()).updateById(any(SysUser.class));
        verify(tokenService, never()).revokeAllRefreshTokens(any(), anyLong());
        verify(loginGuard, never()).clear(anyString());
    }

    @Test
    void resetPasswordOnUnknownUserFails() {
        when(userMapper.selectById(9L)).thenReturn(null);

        assertEquals("user.notFound", keyOf(() -> service.resetPassword(9L, "Temp#Pass1", 9L)));

        verify(tokenService, never()).revokeAllRefreshTokens(any(), anyLong());
    }

    @Test
    void unlockClearsTheFailureCounterUnderTheUsersUsername() {
        when(userMapper.selectById(2L)).thenReturn(user(2L, "ops", 1, "x"));

        service.unlock(2L);

        verify(loginGuard).clear("admin:ops");
    }

    // ────────────────────────── 分配角色 ──────────────────────────

    @Test
    void assignRolesIsVettedByThePrivilegeGuardBeforeWriting() {
        when(userMapper.selectById(2L)).thenReturn(user(2L, "ops", 1, "x"));

        service.assignRoles(2L, List.of(5L), 9L);

        verify(privilegeGuard).checkUserRoles(2L, List.of(5L), 9L);
        verify(userRoleMapper).delete(any());
        verify(userRoleMapper, times(1)).insert(roleCaptor.capture());
        assertEquals(new SysUserRole(2L, 5L), roleCaptor.getValue());
    }

    @Test
    void assignRolesRejectedByTheGuardChangesNothing() {
        when(userMapper.selectById(2L)).thenReturn(user(2L, "ops", 1, "x"));
        doThrow(new BizException("super_admin 角色只属于内置管理员，不能分配给其他账号", "role.superNotAssignable"))
                .when(privilegeGuard).checkUserRoles(2L, List.of(1L), 9L);

        assertEquals("role.superNotAssignable", keyOf(() -> service.assignRoles(2L, List.of(1L), 9L)));

        // 全量替换语义：守卫拦下时连原有的角色绑定都不能动
        verify(userRoleMapper, never()).delete(any());
        verify(userRoleMapper, never()).insert(any(SysUserRole.class));
    }

    @Test
    void assignRolesWithNullListOnlyClearsBindings() {
        when(userMapper.selectById(2L)).thenReturn(user(2L, "ops", 1, "x"));

        service.assignRoles(2L, null, 9L);

        verify(privilegeGuard).checkUserRoles(2L, null, 9L);
        verify(userRoleMapper).delete(any());
        verify(userRoleMapper, never()).insert(any(SysUserRole.class));
    }

    @Test
    void assignRolesRequiresAnExistingUser() {
        when(userMapper.selectById(9L)).thenReturn(null);

        assertEquals("user.notFound", keyOf(() -> service.assignRoles(9L, List.of(5L), 1L)));

        verify(privilegeGuard, never()).checkUserRoles(any(), any(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void roleIdsOfQueriesByUserId() {
        when(userRoleMapper.selectList(any())).thenReturn(List.of(new SysUserRole(2L, 5L), new SysUserRole(2L, 7L)));

        assertEquals(List.of(5L, 7L), service.roleIdsOf(2L));

        ArgumentCaptor<Wrapper<SysUserRole>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(userRoleMapper).selectList(captor.capture());
        assertTrue(TestSupport.sql(captor.getValue()).contains("user_id"));
        assertTrue(TestSupport.params(captor.getValue()).contains(2L));
    }

    // ────────────────────────── 删除 ──────────────────────────

    @Test
    void builtinAdminAndTheSignedInAccountCannotBeDeleted() {
        assertEquals("user.builtinNoDelete", keyOf(() -> service.delete(1L, 2L)));
        assertEquals("user.noDeleteSelf", keyOf(() -> service.delete(2L, 2L)));

        verify(userMapper, never()).deleteById(any(Long.class));
        verify(userRoleMapper, never()).delete(any());
    }

    @Test
    void deletingAUserRemovesRoleBindingsAndSessions() {
        service.delete(2L, 1L);

        verify(privilegeGuard).checkTargetUser(2L, 1L);
        verify(userMapper).deleteById(2L);
        verify(userRoleMapper).delete(any());
        verify(tokenService).revokeAllRefreshTokens(Domain.ADMIN, 2L);
    }

    // ────────────────────────── 列表 ──────────────────────────

    @Test
    @SuppressWarnings("unchecked")
    void pageFiltersByKeywordAndStatusWithinTheSizeCap() {
        Page<SysUser> result = new Page<>();
        when(userMapper.selectPage(any(), any())).thenReturn(result);

        assertSame(result, service.page(0, 100_000, "op", 1));

        ArgumentCaptor<Page<SysUser>> page = ArgumentCaptor.forClass(Page.class);
        ArgumentCaptor<Wrapper<SysUser>> query = ArgumentCaptor.forClass(Wrapper.class);
        verify(userMapper).selectPage(page.capture(), query.capture());
        assertEquals(1, page.getValue().getCurrent(), "页码最小为 1");
        assertEquals(200, page.getValue().getSize(), "size 夹到上限，不能借分页参数拉全表");
        String sql = TestSupport.sql(query.getValue());
        assertTrue(sql.contains("username LIKE") && sql.contains("nickname LIKE"), sql);
        assertTrue(sql.contains("status ="), sql);
        assertTrue(sql.contains("ORDER BY created_at DESC"), sql);
        assertTrue(TestSupport.params(query.getValue()).contains("%op%"));
        assertTrue(TestSupport.params(query.getValue()).contains(1));
    }

    // ────────────────────────── 登录 ──────────────────────────

    @Test
    void successfulLoginClearsTheCounterAndLogsIt() {
        SysUser ops = user(2L, "ops", 1, "Secret#Pass1");
        when(userMapper.selectOne(any())).thenReturn(ops);

        SysUser logged = service.login("ops", "Secret#Pass1", CAPTCHA, "10.0.0.9", "Mozilla/5.0");

        assertSame(ops, logged);
        verify(loginGuard).checkAndVerifyCaptcha("admin:ops", CAPTCHA);
        verify(loginGuard).clear("admin:ops");
        verify(loginGuard, never()).onPasswordFail(anyString());
        SysLoginLog log = insertedLoginLog();
        assertEquals(2L, log.getUserId());
        assertEquals("ops", log.getUsername());
        assertEquals("10.0.0.9", log.getIp());
        assertEquals("Mozilla/5.0", log.getUserAgent());
        assertEquals(1, log.getSuccess());
        assertEquals("", log.getFailReason());
    }

    @Test
    void wrongPasswordCountsAsFailureAndIsLogged() {
        when(userMapper.selectOne(any())).thenReturn(user(2L, "ops", 1, "Secret#Pass1"));
        BizException failure = new BizException("账号或密码错误…", "login.badCredentials", 3, 6, 24L, 0L);
        when(loginGuard.onPasswordFail("admin:ops")).thenReturn(failure);

        assertSame(failure, assertThrows(BizException.class,
                () -> service.login("ops", "wrong", CAPTCHA, "10.0.0.9", "Mozilla/5.0")));

        SysLoginLog log = insertedLoginLog();
        assertEquals(0, log.getSuccess());
        assertNull(log.getUserId());
        assertEquals("ops", log.getUsername(), "失败也保留用户名，便于排查撞库");
        assertEquals("10.0.0.9", log.getIp());
        assertEquals(failure.getMessage(), log.getFailReason());
        verify(loginGuard, never()).clear(anyString());
        verify(tokenService, never()).issueAccessToken(any(), anyLong(), any(), any());
    }

    @Test
    void unknownUsernameIsIndistinguishableFromWrongPassword() {
        when(userMapper.selectOne(any())).thenReturn(null);
        BizException failure = new BizException("账号或密码错误…", "login.badCredentials", 1, 6, 24L, 0L);
        when(loginGuard.onPasswordFail("admin:nobody")).thenReturn(failure);

        assertSame(failure, assertThrows(BizException.class,
                () -> service.login("nobody", "whatever", CAPTCHA, "10.0.0.9", "ua")));

        verify(loginGuard).onPasswordFail("admin:nobody"); // 账号不存在同样计数，避免被探测差异
    }

    @Test
    void lockedOrCaptchaBlockedAttemptStopsBeforeThePasswordCheck() {
        BizException locked = new BizException(423, "已锁定", "login.locked", 6, 24L, 0L);
        doThrow(locked).when(loginGuard).checkAndVerifyCaptcha("admin:ops", CAPTCHA);

        assertSame(locked, assertThrows(BizException.class,
                () -> service.login("ops", "Secret#Pass1", CAPTCHA, "10.0.0.9", "ua")));

        verify(userMapper, never()).selectOne(any());
        verify(loginGuard, never()).onPasswordFail(anyString());
        assertEquals("已锁定", insertedLoginLog().getFailReason());
    }

    @Test
    void disabledAccountWithCorrectPasswordIsRefusedWith403() {
        // 登录接口的 401 会被前端当成「会话过期」静默处理：禁用要用 403 才能弹出提示
        when(userMapper.selectOne(any())).thenReturn(user(2L, "ops", 0, "Secret#Pass1"));

        BizException e = assertThrows(BizException.class,
                () -> service.login("ops", "Secret#Pass1", CAPTCHA, "10.0.0.9", "ua"));

        assertEquals(403, e.getCode());
        assertEquals("auth.disabled", e.getMsgKey());
        verify(loginGuard, never()).onPasswordFail(anyString()); // 密码是对的，不算失败
        verify(loginGuard, never()).clear(anyString());
        assertEquals(0, insertedLoginLog().getSuccess());
    }

    @Test
    void loginSucceedsEvenWhenTheLogWriteFails() {
        SysUser ops = user(2L, "ops", 1, "Secret#Pass1");
        when(userMapper.selectOne(any())).thenReturn(ops);
        when(loginLogMapper.insert(any(SysLoginLog.class))).thenThrow(new RuntimeException("db down"));

        assertSame(ops, service.login("ops", "Secret#Pass1", CAPTCHA, "10.0.0.9", "ua"));
    }

    @Test
    void logFieldsAreTruncatedToColumnWidths() {
        when(userMapper.selectOne(any())).thenReturn(user(2L, "ops", 1, "Secret#Pass1"));

        service.login("ops", "Secret#Pass1", CAPTCHA, "10.0.0.9", "u".repeat(600));

        assertEquals(255, insertedLoginLog().getUserAgent().length());
    }

    @Test
    void overlongUsernameFailsToLogInButIsStillLogged() {
        when(userMapper.selectOne(any())).thenReturn(null);
        when(loginGuard.onPasswordFail(anyString()))
                .thenReturn(new BizException("x".repeat(300), "login.badCredentials", 1, 6, 24L, 0L));
        String username = "u".repeat(100);

        assertThrows(BizException.class, () -> service.login(username, "pw", CAPTCHA, "10.0.0.9", "ua"));

        SysLoginLog log = insertedLoginLog();
        assertEquals(64, log.getUsername().length());
        assertEquals(128, log.getFailReason().length());
    }

    // ────────────────────────── 分配角色：目标账号校验 ──────────────────────────

    @Test
    void assignRolesIsAlsoVettedAgainstTheTargetAccount() {
        when(userMapper.selectById(2L)).thenReturn(user(2L, "ops", 1, "x"));
        // 清空一个权限更高账号的角色，同样是在动别人的访问能力：与编辑 / 重置密码 / 删除同一口径
        doThrow(new BizException("不能操作权限超出自己的账号", "user.targetBeyondOwn"))
                .when(privilegeGuard).checkTargetUser(2L, 9L);

        assertEquals("user.targetBeyondOwn", keyOf(() -> service.assignRoles(2L, List.of(), 9L)));

        verify(privilegeGuard, never()).checkUserRoles(any(), any(), any());
        verify(userRoleMapper, never()).delete(any());
        verify(userRoleMapper, never()).insert(any(SysUserRole.class));
    }

    @Test
    void clearingSomeonesRolesPassesOnceTheTargetCheckDoes() {
        when(userMapper.selectById(2L)).thenReturn(user(2L, "ops", 1, "x"));

        service.assignRoles(2L, null, 9L);

        verify(privilegeGuard).checkTargetUser(2L, 9L);
        verify(userRoleMapper).delete(any());
    }

    // ────────────────────────── 登录日志 vs 来源限流 ──────────────────────────

    @Test
    void aRequestRejectedByTheSourceLimitLeavesNoLoginLogRow() {
        // 被刷出来的请求不记日志——记了就等于给刷表的人开了写入口
        BizException throttled = new BizException(ApiCodes.IP_THROTTLED, "登录尝试过于频繁，请稍后再试", "login.ipThrottled");
        doThrow(throttled).when(loginGuard).checkAndVerifyCaptcha("admin:ops", CAPTCHA);

        assertSame(throttled, assertThrows(BizException.class,
                () -> service.login("ops", "Secret#Pass1", CAPTCHA, "203.0.113.9", "ua")));

        verify(loginLogMapper, never()).insert(any(SysLoginLog.class));
    }
}
