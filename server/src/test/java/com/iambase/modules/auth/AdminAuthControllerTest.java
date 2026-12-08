package com.iambase.modules.auth;

import com.iambase.common.BizException;
import com.iambase.modules.system.entity.SysUser;
import com.iambase.modules.system.service.SysMenuService;
import com.iambase.modules.system.service.SysUserService;
import com.iambase.security.AuthContext;
import com.iambase.security.Domain;
import com.iambase.security.TokenService;
import com.iambase.testutil.ControllerTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 管理员域认证接口：登录 / 刷新 / 登出 / 个人信息 / 动态菜单 / 本人维护 */
@ExtendWith(MockitoExtension.class)
class AdminAuthControllerTest {

    private static final String BASE = "/api/admin/auth";

    @Mock
    private TokenService tokenService;
    @Mock
    private SysUserService userService;
    @Mock
    private SysMenuService menuService;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = ControllerTestSupport.mockMvc(new AdminAuthController(tokenService, userService, menuService));
    }

    @AfterEach
    void cleanUp() {
        AuthContext.clear();
    }

    private static SysUser user(Integer tokenVersion, boolean mustChange) {
        SysUser user = new SysUser();
        user.setId(2L);
        user.setUsername("ops");
        user.setNickname("运维");
        user.setEmail("ops@example.com");
        user.setPhone("13812345678");
        user.setStatus(1);
        user.setTokenVersion(tokenVersion);
        user.setMustChangePwd(mustChange ? 1 : 0);
        return user;
    }

    private void signIn(long userId) {
        AuthContext.set(new AuthContext.Principal(userId, "ops", Domain.ADMIN, Set.of("user:list")));
    }

    private void stubTokens(Integer tokenVersion) {
        when(tokenService.issueAccessToken(Domain.ADMIN, 2L, "ops", tokenVersion)).thenReturn("access-token");
        when(tokenService.issueRefreshToken(eq(Domain.ADMIN), eq(2L), any())).thenReturn("refresh-token");
    }

    // ────────────────────────── 登录 ──────────────────────────

    @Test
    void loginReturnsTheTokenPairAndTheForcedChangeFlag() throws Exception {
        SysUser user = user(0, true);
        when(userService.login(eq("ops"), eq("Secret#Pass1"), isNull(), eq("127.0.0.1"), eq("Mozilla/5.0")))
                .thenReturn(user);
        when(userService.mustChangePassword(user, "Secret#Pass1")).thenReturn(true);
        stubTokens(0);

        mvc.perform(post(BASE + "/login").contentType(MediaType.APPLICATION_JSON)
                        .header("User-Agent", "Mozilla/5.0")
                        .content("{\"username\":\"ops\",\"password\":\"Secret#Pass1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.accessToken").value("access-token"))
                .andExpect(jsonPath("$.data.refreshToken").value("refresh-token"))
                .andExpect(jsonPath("$.data.mustChangePassword").value(true));
    }

    @Test
    void loginFlagIsFalseOnceThePasswordIsTheUsersOwn() throws Exception {
        SysUser user = user(0, false);
        when(userService.login(eq("ops"), any(), any(), any(), any())).thenReturn(user);
        when(userService.mustChangePassword(user, "Secret#Pass1")).thenReturn(false);
        stubTokens(0);

        mvc.perform(post(BASE + "/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"ops\",\"password\":\"Secret#Pass1\"}"))
                .andExpect(jsonPath("$.data.mustChangePassword").value(false));
    }

    @Test
    void loginPassesTheClientIpFromTheLastProxyHopAndTheCaptchaAttempt() throws Exception {
        SysUser user = user(0, false);
        when(userService.login(any(), any(), any(), any(), any())).thenReturn(user);
        when(userService.mustChangePassword(user, "pw")).thenReturn(false);
        stubTokens(0);

        mvc.perform(post(BASE + "/login").contentType(MediaType.APPLICATION_JSON)
                        .header("X-Forwarded-For", "203.0.113.7, 10.0.0.1")
                        .content("{\"username\":\"ops\",\"password\":\"pw\","
                                + "\"captcha\":{\"captchaId\":\"c1\",\"offset\":120,\"costMillis\":400}}"))
                .andExpect(status().isOk());

        verify(userService).login(eq("ops"), eq("pw"),
                eq(new com.iambase.modules.captcha.SlideCaptchaService.Attempt("c1", 120, 400L)),
                eq("10.0.0.1"), isNull());
    }

    @Test
    void loginFailuresComeBackAsBusinessErrors() throws Exception {
        when(userService.login(any(), any(), any(), any(), any()))
                .thenThrow(new BizException(423, "已锁定", "login.locked", 6, 24L, 0L));

        mvc.perform(post(BASE + "/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"ops\",\"password\":\"wrong\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(423))
                .andExpect(jsonPath("$.msg").value("密码连续错误 6 次，账号已锁定 24 小时，到期自动解锁，也可联系管理员提前解锁"));

        verify(tokenService, never()).issueAccessToken(any(), anyLong(), any(), any());
    }

    @Test
    void loginInputIsValidated() throws Exception {
        String[][] cases = {
                {"{\"username\":\"\",\"password\":\"x\"}", "username"},
                {"{\"password\":\"x\"}", "username"},
                {"{\"username\":\"ops\",\"password\":\"\"}", "password"},
                {"{\"username\":\"" + "u".repeat(65) + "\",\"password\":\"x\"}", "用户名最长64字符"},
                {"{\"username\":\"ops\",\"password\":\"" + "p".repeat(73) + "\"}", "密码最长72字符"},
        };
        for (String[] bodyAndMessage : cases) {
            mvc.perform(post(BASE + "/login").contentType(MediaType.APPLICATION_JSON).content(bodyAndMessage[0]))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(400))
                    .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString(bodyAndMessage[1])));
        }

        verify(userService, never()).login(any(), any(), any(), any(), any());
    }

    // ────────────────────────── 刷新 / 登出 ──────────────────────────

    @Test
    void refreshRotatesIntoANewTokenPairForAnActiveAccount() throws Exception {
        when(tokenService.consumeRefreshToken("rt", Domain.ADMIN)).thenReturn(2L);
        when(userService.requireUser(2L)).thenReturn(user(3, false));
        stubTokens(3);

        mvc.perform(post(BASE + "/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"rt\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.accessToken").value("access-token"))
                .andExpect(jsonPath("$.data.refreshToken").value("refresh-token"));
    }

    @Test
    void refreshIsRefusedForADisabledAccount() throws Exception {
        SysUser disabled = user(0, false);
        disabled.setStatus(0);
        when(tokenService.consumeRefreshToken("rt", Domain.ADMIN)).thenReturn(2L);
        when(userService.requireUser(2L)).thenReturn(disabled);

        mvc.perform(post(BASE + "/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"rt\"}"))
                .andExpect(jsonPath("$.code").value(401))
                .andExpect(jsonPath("$.msg").value("账号已被禁用"));

        verify(tokenService, never()).issueAccessToken(any(), anyLong(), any(), any());
    }

    @Test
    void aConsumedRefreshTokenCannotBeReplayed() throws Exception {
        when(tokenService.consumeRefreshToken("rt", Domain.ADMIN))
                .thenThrow(new BizException(401, "refresh token 无效", "refresh.invalid"));

        mvc.perform(post(BASE + "/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"rt\"}"))
                .andExpect(jsonPath("$.code").value(401))
                .andExpect(jsonPath("$.msg").value("refresh token 无效"));
    }

    @Test
    void logoutRevokesThePresentedTokenAndToleratesAnEmptyBody() throws Exception {
        mvc.perform(post(BASE + "/logout").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"rt\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mvc.perform(post(BASE + "/logout"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mvc.perform(post(BASE + "/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + "r".repeat(65) + "\"}"))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.msg").value("refreshToken 长度不正确"));

        verify(tokenService).revokeRefreshToken("rt");
        verify(tokenService, never()).revokeAllRefreshTokens(any(), anyLong());
    }

    // ────────────────────────── 当前账号 ──────────────────────────

    @Test
    void meReturnsTheProfilePermissionsAndTheForcedChangeFlag() throws Exception {
        signIn(2L);
        SysUser user = user(0, true);
        when(userService.requireUser(2L)).thenReturn(user);
        when(userService.mustChangePassword(user)).thenReturn(true);

        mvc.perform(get(BASE + "/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value("2"))
                .andExpect(jsonPath("$.data.username").value("ops"))
                .andExpect(jsonPath("$.data.nickname").value("运维"))
                .andExpect(jsonPath("$.data.email").value("ops@example.com"))
                .andExpect(jsonPath("$.data.phone").value("13812345678"))
                .andExpect(jsonPath("$.data.perms[0]").value("user:list"))
                .andExpect(jsonPath("$.data.mustChangePassword").value(true))
                .andExpect(jsonPath("$.data.passwordHash").doesNotExist());
    }

    @Test
    void menusAreBuiltForTheSignedInUser() throws Exception {
        signIn(2L);
        SysMenuService.MenuNode dashboard = new SysMenuService.MenuNode(100L, 0L, "首页", 2, "/dashboard",
                "dashboard/index", "", "HomeFilled", 0, 1, List.of());
        when(menuService.userTree(2L)).thenReturn(List.of(dashboard));

        mvc.perform(get(BASE + "/menus"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value("100"))
                .andExpect(jsonPath("$.data[0].path").value("/dashboard"))
                .andExpect(jsonPath("$.data[0].name").value("首页"))
                .andExpect(jsonPath("$.data[0].children").isArray());
    }

    @Test
    void profileUpdatesOnlyTheSignedInUsersContactFields() throws Exception {
        signIn(2L);

        mvc.perform(put(BASE + "/profile").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nickname\":\"运维\",\"email\":\"ops@example.com\",\"phone\":\"+8613800138000\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        verify(userService).updateOwnProfile(2L, "运维", "ops@example.com", "+8613800138000");
    }

    @Test
    void profileRejectsMalformedContactsBeforeReachingTheService() throws Exception {
        signIn(2L);

        mvc.perform(put(BASE + "/profile").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"ops\"}"))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.msg").value("email 邮箱格式不正确"));
        mvc.perform(put(BASE + "/profile").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"23812345678\"}"))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.msg").value("phone 手机号格式不正确"));
        mvc.perform(put(BASE + "/profile").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"8613800138000\"}"))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.msg").value("phone 手机号格式不正确"));
        mvc.perform(put(BASE + "/profile").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nickname\":\"" + "n".repeat(65) + "\"}"))
                .andExpect(jsonPath("$.code").value(400));

        verify(userService, never()).updateOwnProfile(any(), any(), any(), any());
    }

    // ────────────────────────── 本人改密 ──────────────────────────

    @Test
    void changingThePasswordHandsBackAFreshTokenPair() throws Exception {
        signIn(2L);
        when(userService.changeOwnPassword(2L, "Old#Pass1", "New#Pass1")).thenReturn(user(1, false));
        stubTokens(1);

        mvc.perform(put(BASE + "/password").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"Old#Pass1\",\"newPassword\":\"New#Pass1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").value("access-token"))
                .andExpect(jsonPath("$.data.refreshToken").value("refresh-token"));

        // 新 access token 必须带上推进后的 token_version
        verify(tokenService).issueAccessToken(Domain.ADMIN, 2L, "ops", 1);
    }

    @Test
    void changingThePasswordRejectsWeakNewPasswords() throws Exception {
        signIn(2L);

        mvc.perform(put(BASE + "/password").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"Old#Pass1\",\"newPassword\":\"abcdefgh\"}"))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.msg").value("newPassword 密码需8-32位，且包含大写、小写、数字、符号中的至少三类"));

        mvc.perform(put(BASE + "/password").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"\",\"newPassword\":\"New#Pass1\"}"))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("oldPassword")));

        verify(userService, never()).changeOwnPassword(any(), any(), any());
    }

    @Test
    void aWrongOldPasswordSurfacesTheBusinessMessage() throws Exception {
        signIn(2L);
        when(userService.changeOwnPassword(2L, "wrong", "New#Pass1"))
                .thenThrow(new BizException("旧密码不正确", "user.oldPasswordWrong"));

        mvc.perform(put(BASE + "/password").contentType(MediaType.APPLICATION_JSON)
                        .header("Accept-Language", "en")
                        .content("{\"oldPassword\":\"wrong\",\"newPassword\":\"New#Pass1\"}"))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.msg").value("Current password is incorrect"));

        verify(tokenService, never()).issueAccessToken(any(), anyLong(), any(), any());
    }
}
