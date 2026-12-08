package com.iambase.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.iambase.common.ApiCodes;
import com.iambase.config.IamProperties;
import com.iambase.modules.member.entity.MemberUser;
import com.iambase.modules.member.mapper.MemberUserMapper;
import com.iambase.modules.system.entity.SysUser;
import com.iambase.modules.system.mapper.SysRefreshTokenMapper;
import com.iambase.modules.system.mapper.SysUserMapper;
import com.iambase.testutil.TestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.resource.ResourceHttpRequestHandler;
import org.springframework.web.util.UrlPathHelper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 认证 + 鉴权拦截器。token 用真实 KeyManager / TokenService 签发（密钥落临时目录），
 * AccountGuard 用真实实现，只把 Mapper 与权限计算换成 mock。
 */
@ExtendWith(MockitoExtension.class)
class AuthInterceptorTest {

    /** 被拦截的端点样本 */
    @SuppressWarnings("unused")
    static class Endpoints {
        public void open() {}

        @RequiresPermission("user:list")
        public void listUsers() {}

        @RequiresPermission("user:delete")
        public void deleteUser() {}

        @PasswordChangeExempt
        public void me() {}
    }

    @SuppressWarnings("unused")
    @RequiresPermission("role:list")
    static class RoleEndpoints {
        public void listRoles() {}
    }

    private static final long ADMIN_ID = 2L;
    private static final String ADMIN_PATH = "/api/admin/users";
    private static final String MEMBER_PATH = "/api/member/auth/me";

    @TempDir
    Path keysDir;

    @Mock
    private SysUserMapper sysUserMapper;
    @Mock
    private MemberUserMapper memberUserMapper;
    @Mock
    private PermissionService permissionService;

    private TokenService tokenService;
    private AuthInterceptor interceptor;
    private MockHttpServletResponse response;

    @BeforeEach
    void setUp() {
        IamProperties props = new IamProperties();
        props.setKeysDir(keysDir);
        tokenService = new TokenService(new KeyManager(props), props,
                Mockito.mock(SysRefreshTokenMapper.class));
        interceptor = new AuthInterceptor(tokenService, permissionService,
                new AccountGuard(sysUserMapper, memberUserMapper), new ObjectMapper(),
                TestSupport.messages());
        response = new MockHttpServletResponse();
        // 本类直接调拦截器、没有 DispatcherServlet 定下的请求语言：按生产默认语言起算，不随机器语言变
        LocaleContextHolder.setLocale(TestSupport.defaultLocale());
    }

    @AfterEach
    void cleanUp() {
        AuthContext.clear();
        LocaleContextHolder.resetLocaleContext();
    }

    private static HandlerMethod handler(Class<?> type, String method) throws NoSuchMethodException {
        return new HandlerMethod(Mockito.mock(type), type.getMethod(method));
    }

    /** Spring 路由匹配后会把命中的模式写进请求属性，拦截器以它判定身份域 */
    private static MockHttpServletRequest request(String method, String uri, String routePattern,
                                                  String bearerToken) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        if (routePattern != null) {
            request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, routePattern);
        }
        if (bearerToken != null) {
            request.addHeader("Authorization", "Bearer " + bearerToken);
        }
        return request;
    }

    private static MockHttpServletRequest request(String method, String path, String bearerToken) {
        return request(method, path, path, bearerToken);
    }

    private String adminToken(long userId, Integer tokenVersion) {
        return tokenService.issueAccessToken(Domain.ADMIN, userId, "ops", tokenVersion);
    }

    private String memberToken(long memberId) {
        return tokenService.issueAccessToken(Domain.MEMBER, memberId, "会员", null);
    }

    private static SysUser admin(Integer status, Integer tokenVersion, Integer mustChangePwd) {
        SysUser user = new SysUser();
        user.setId(ADMIN_ID);
        user.setUsername("ops");
        user.setStatus(status);
        user.setTokenVersion(tokenVersion);
        user.setMustChangePwd(mustChangePwd);
        return user;
    }

    /** 启用、token_version 为 0、密码已由本人接管的管理员 */
    private SysUser activeAdmin() {
        return admin(1, 0, 0);
    }

    private static MemberUser member(long id, Integer status) {
        MemberUser member = new MemberUser();
        member.setId(id);
        member.setNickname("会员");
        member.setStatus(status);
        return member;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> body() throws Exception {
        return new ObjectMapper().readValue(response.getContentAsString(StandardCharsets.UTF_8), Map.class);
    }

    /** 被拒绝：HTTP 状态码与响应体 code 都是 401 / 403 这类合法值时二者相同 */
    private void assertDenied(int code, String msg) throws Exception {
        assertDenied(code, code, msg);
    }

    private void assertDenied(int httpStatus, int bodyCode, String msg) throws Exception {
        assertFalse(interceptor.preHandle(lastRequest, response, lastHandler), "应当被拒绝");
        assertEquals(httpStatus, response.getStatus());
        assertEquals(bodyCode, body().get("code"));
        assertEquals(msg, body().get("msg"));
        assertNull(AuthContext.get(), "被拒绝的请求不得留下 Principal");
    }

    // preHandle 的入参先记下来，供 assertDenied 复用
    private MockHttpServletRequest lastRequest;
    private Object lastHandler;

    private void attempting(MockHttpServletRequest request, Object handler) {
        lastRequest = request;
        lastHandler = handler;
        response = new MockHttpServletResponse();
    }

    private void verifyNoPermissionLookup() {
        verify(permissionService, never()).permsOf(anyLong());
    }

    // ────────────────────────── 放行条件 ──────────────────────────

    @Test
    void nonControllerHandlersAreNotGuarded() throws Exception {
        assertTrue(interceptor.preHandle(request("GET", ADMIN_PATH, null), response,
                new ResourceHttpRequestHandler()));
        assertEquals(200, response.getStatus());
    }

    @Test
    void corsPreflightIsNotGuarded() throws Exception {
        assertTrue(interceptor.preHandle(request("OPTIONS", ADMIN_PATH, null), response,
                handler(Endpoints.class, "listUsers")));
    }

    // ────────────────────────── 身份域 ──────────────────────────

    @Test
    void missingBearerTokenIsRejectedWith401() throws Exception {
        attempting(request("GET", ADMIN_PATH, null), handler(Endpoints.class, "listUsers"));
        assertDenied(401, "未登录");
        verify(sysUserMapper, never()).selectById(any());

        // Authorization 头存在但不是 Bearer 方案：按未登录处理，不拿去验签
        for (String header : java.util.List.of("raw-token-without-bearer-prefix", "Basic dXNlcjpwYXNz", "Bearer")) {
            MockHttpServletRequest request = request("GET", ADMIN_PATH, null);
            request.addHeader("Authorization", header);
            attempting(request, handler(Endpoints.class, "listUsers"));
            assertFalse(interceptor.preHandle(lastRequest, response, lastHandler), header);
            assertEquals(401, response.getStatus(), header);
            assertEquals("未登录", body().get("msg"), header);
        }
        verify(sysUserMapper, never()).selectById(any()); // 没有可验的 token 就不会落到账号查询
    }

    @Test
    void garbageBearerTokenIsRejectedAsMalformed() throws Exception {
        attempting(request("GET", ADMIN_PATH, "not-a-jwt"), handler(Endpoints.class, "open"));
        assertDenied(401, "token 格式错误");
        verify(sysUserMapper, never()).selectById(any());

        // 带了 Bearer 方案但 token 为空
        MockHttpServletRequest empty = request("GET", ADMIN_PATH, null);
        empty.addHeader("Authorization", "Bearer ");
        attempting(empty, handler(Endpoints.class, "open"));
        assertDenied(401, "token 格式错误");
    }

    @Test
    void memberTokenCannotEnterTheAdminDomain() throws Exception {
        attempting(request("GET", ADMIN_PATH, memberToken(9L)), handler(Endpoints.class, "open"));
        assertDenied(401, "token 身份域不匹配");
        verify(sysUserMapper, never()).selectById(any()); // 验签阶段就被拒，不会落到管理域账号查询
    }

    @Test
    void adminTokenCannotEnterTheMemberDomain() throws Exception {
        attempting(request("GET", MEMBER_PATH, adminToken(ADMIN_ID, 0)), handler(Endpoints.class, "open"));
        assertDenied(401, "token 身份域不匹配");
        verify(memberUserMapper, never()).selectById(any());
    }

    @Test
    void domainComesFromTheMatchedRouteNotTheRawUri() throws Exception {
        // 原始 URI 为 /api/%61dmin/…（解码后才是 /api/admin/…），照样命中管理端 handler。
        // 身份域必须按匹配到的路由判定，否则会员 token 可以敲开管理端接口
        attempting(request("GET", "/api/%61dmin/users", ADMIN_PATH, memberToken(9L)),
                handler(Endpoints.class, "open"));
        assertDenied(401, "token 身份域不匹配");
        verify(memberUserMapper, never()).selectById(any());
    }

    @Test
    void fallsBackToTheDecodedPathWhenRouteAttributeIsMissing() throws Exception {
        // 非路由分发场景没有路由属性：用解码后的路径兜底（FrameworkServlet 对每个请求都会先解析并缓存）
        MockHttpServletRequest request = request("GET", "/api/%61dmin/users", null, memberToken(9L));
        UrlPathHelper.defaultInstance.resolveAndCacheLookupPath(request);
        attempting(request, handler(Endpoints.class, "open"));
        assertFalse(interceptor.preHandle(lastRequest, response, lastHandler));
        assertEquals(401, response.getStatus());
        assertEquals("token 身份域不匹配", body().get("msg"));
        verify(memberUserMapper, never()).selectById(any());
    }

    @Test
    void routesOutsideAdminPrefixAreTreatedAsMemberDomain() {
        assertEquals(Domain.ADMIN,
                AuthInterceptor.domainOf(request("GET", "/api/admin", "/api/admin", null)));
        assertEquals(Domain.ADMIN,
                AuthInterceptor.domainOf(request("GET", "/x", "/api/admin/users/{id}/roles", null)));
        assertEquals(Domain.MEMBER,
                AuthInterceptor.domainOf(request("GET", "/api/member/auth/me", "/api/member/auth/me", null)));
        // 判定是前缀匹配：/api/admin… 一律按管理域（更严格的一侧）处理
        assertEquals(Domain.ADMIN,
                AuthInterceptor.domainOf(request("GET", "/x", "/api/adminx/users", null)));
        assertEquals(Domain.MEMBER,
                AuthInterceptor.domainOf(request("GET", "/x", "/api/public/ping", null)));
    }

    // ────────────────────────── 管理员域 ──────────────────────────

    @Test
    void validAdminTokenPopulatesAuthContextWithPermissions() throws Exception {
        when(sysUserMapper.selectById(ADMIN_ID)).thenReturn(admin(1, 3, 0));
        when(permissionService.permsOf(ADMIN_ID)).thenReturn(Set.of("user:list"));

        assertTrue(interceptor.preHandle(request("GET", ADMIN_PATH, adminToken(ADMIN_ID, 3)),
                response, handler(Endpoints.class, "listUsers")));

        AuthContext.Principal principal = AuthContext.get();
        assertEquals(ADMIN_ID, principal.userId());
        assertEquals("ops", principal.username());
        assertEquals(Domain.ADMIN, principal.domain());
        assertEquals(Set.of("user:list"), principal.perms());
    }

    @Test
    void authContextIsClearedAfterRequestCompletes() throws Exception {
        when(sysUserMapper.selectById(ADMIN_ID)).thenReturn(activeAdmin());
        when(permissionService.permsOf(ADMIN_ID)).thenReturn(Set.of());
        assertTrue(interceptor.preHandle(request("GET", ADMIN_PATH, adminToken(ADMIN_ID, 0)),
                response, handler(Endpoints.class, "open")));

        interceptor.afterCompletion(null, null, null, null);

        assertNull(AuthContext.get(), "线程池复用，残留的 Principal 会串到下一个请求");
    }

    @Test
    void stalePrincipalFromAnEarlierRequestIsNeverReused() throws Exception {
        AuthContext.set(new AuthContext.Principal(99L, "ghost", Domain.ADMIN, Set.of("*")));

        // 上一个请求在 deny 路径返回时 afterCompletion 不会执行：本次请求一开始就要清掉
        attempting(request("GET", ADMIN_PATH, null), handler(Endpoints.class, "open"));
        assertDenied(401, "未登录");

        when(sysUserMapper.selectById(ADMIN_ID)).thenReturn(activeAdmin());
        when(permissionService.permsOf(ADMIN_ID)).thenReturn(Set.of());
        assertTrue(interceptor.preHandle(request("GET", ADMIN_PATH, adminToken(ADMIN_ID, 0)),
                response, handler(Endpoints.class, "open")));
        assertEquals(ADMIN_ID, AuthContext.get().userId(), "必须取 token 对应的账号，而不是残留的 ghost");
    }

    @Test
    void deletedAdminIsRejected() throws Exception {
        when(sysUserMapper.selectById(ADMIN_ID)).thenReturn(null);
        attempting(request("GET", ADMIN_PATH, adminToken(ADMIN_ID, 0)), handler(Endpoints.class, "open"));
        assertDenied(401, "用户不存在");
        verifyNoPermissionLookup();
    }

    @Test
    void disabledAdminIsRejectedImmediately() throws Exception {
        when(sysUserMapper.selectById(ADMIN_ID)).thenReturn(admin(0, 0, 0));
        attempting(request("GET", ADMIN_PATH, adminToken(ADMIN_ID, 0)), handler(Endpoints.class, "open"));
        assertDenied(401, "账号已被禁用");
        verifyNoPermissionLookup();
    }

    @Test
    void adminWithNullStatusOrVersionIsRejected() throws Exception {
        when(sysUserMapper.selectById(ADMIN_ID)).thenReturn(admin(null, 0, 0), admin(1, null, 0));
        attempting(request("GET", ADMIN_PATH, adminToken(ADMIN_ID, 0)), handler(Endpoints.class, "open"));
        assertFalse(interceptor.preHandle(lastRequest, response, lastHandler));

        attempting(request("GET", ADMIN_PATH, adminToken(ADMIN_ID, 0)), handler(Endpoints.class, "open"));
        assertFalse(interceptor.preHandle(lastRequest, response, lastHandler));
        assertEquals(401, response.getStatus());
        verifyNoPermissionLookup();
    }

    @Test
    void staleTokenVersionIsRejectedAfterPasswordChange() throws Exception {
        // token 里的 ver 是 0，库里已 +1：改密 / 重置密码后旧 access token 立即失效
        when(sysUserMapper.selectById(ADMIN_ID)).thenReturn(admin(1, 1, 0));
        attempting(request("GET", ADMIN_PATH, adminToken(ADMIN_ID, 0)), handler(Endpoints.class, "open"));
        assertDenied(401, "登录状态已失效，请重新登录");
        verifyNoPermissionLookup();
    }

    @Test
    void tokenWithoutVersionIsRejectedForAdmins() throws Exception {
        // 管理域签发时未带 token_version 的 token 一律不接受
        when(sysUserMapper.selectById(ADMIN_ID)).thenReturn(activeAdmin());
        String noVersion = tokenService.issueAccessToken(Domain.ADMIN, ADMIN_ID, "ops", null);
        attempting(request("GET", ADMIN_PATH, noVersion), handler(Endpoints.class, "open"));
        assertDenied(401, "登录状态已失效，请重新登录");
        verifyNoPermissionLookup();
    }

    // ────────────────────────── 强制改密 ──────────────────────────

    @Test
    void adminWithIssuedPasswordIsConfinedToThePasswordChangeFlow() throws Exception {
        // 密码由他人发放且本人尚未修改：除改密流程需要的接口外一律 4003
        when(sysUserMapper.selectById(ADMIN_ID)).thenReturn(admin(1, 0, 1));
        when(permissionService.permsOf(ADMIN_ID)).thenReturn(Set.of("user:list"));

        attempting(request("GET", ADMIN_PATH, adminToken(ADMIN_ID, 0)), handler(Endpoints.class, "listUsers"));
        // 4003 不是合法的 HTTP 状态码：HTTP 层落 403，业务码在响应体里
        assertDenied(403, ApiCodes.PASSWORD_CHANGE_REQUIRED, "请先修改初始密码后再继续操作");

        attempting(request("GET", ADMIN_PATH, adminToken(ADMIN_ID, 0)), handler(Endpoints.class, "me"));
        assertTrue(interceptor.preHandle(lastRequest, response, lastHandler), "改密流程依赖的接口放行");
        assertEquals(ADMIN_ID, AuthContext.get().userId());
    }

    @Test
    void passwordChangeGateAppliesEvenWithoutPermissionAnnotation() throws Exception {
        when(sysUserMapper.selectById(ADMIN_ID)).thenReturn(admin(1, 0, 1));
        when(permissionService.permsOf(ADMIN_ID)).thenReturn(Set.of());

        attempting(request("GET", ADMIN_PATH, adminToken(ADMIN_ID, 0)), handler(Endpoints.class, "open"));
        // 4003 不是合法的 HTTP 状态码：HTTP 层落 403，业务码在响应体里
        assertDenied(403, ApiCodes.PASSWORD_CHANGE_REQUIRED, "请先修改初始密码后再继续操作");
    }

    @Test
    void passwordChangeGateAppliesBeforePermissionCheck() throws Exception {
        when(sysUserMapper.selectById(ADMIN_ID)).thenReturn(admin(1, 0, 1));
        when(permissionService.permsOf(ADMIN_ID)).thenReturn(Set.of("user:list"));

        // 没有 user:delete 且待改密：应提示先改密（4003），而不是暴露 403
        attempting(request("DELETE", ADMIN_PATH, adminToken(ADMIN_ID, 0)), handler(Endpoints.class, "deleteUser"));
        // 4003 不是合法的 HTTP 状态码：HTTP 层落 403，业务码在响应体里
        assertDenied(403, ApiCodes.PASSWORD_CHANGE_REQUIRED, "请先修改初始密码后再继续操作");
    }

    // ────────────────────────── 权限点 ──────────────────────────

    @Test
    void endpointWithoutAnnotationNeedsNoPermission() throws Exception {
        when(sysUserMapper.selectById(ADMIN_ID)).thenReturn(activeAdmin());
        when(permissionService.permsOf(ADMIN_ID)).thenReturn(Set.of());

        assertTrue(interceptor.preHandle(request("GET", ADMIN_PATH, adminToken(ADMIN_ID, 0)),
                response, handler(Endpoints.class, "open")));
    }

    @Test
    void missingPermissionIsRejectedWith403() throws Exception {
        when(sysUserMapper.selectById(ADMIN_ID)).thenReturn(activeAdmin());
        when(permissionService.permsOf(ADMIN_ID)).thenReturn(Set.of("user:list"));

        attempting(request("DELETE", ADMIN_PATH, adminToken(ADMIN_ID, 0)), handler(Endpoints.class, "deleteUser"));
        assertDenied(403, "无权限: user:delete");
    }

    @Test
    void grantedPermissionPasses() throws Exception {
        when(sysUserMapper.selectById(ADMIN_ID)).thenReturn(activeAdmin());
        when(permissionService.permsOf(ADMIN_ID)).thenReturn(Set.of("user:delete"));

        assertTrue(interceptor.preHandle(request("DELETE", ADMIN_PATH, adminToken(ADMIN_ID, 0)),
                response, handler(Endpoints.class, "deleteUser")));
    }

    @Test
    void superAdminWildcardSkipsPermissionChecks() throws Exception {
        when(sysUserMapper.selectById(ADMIN_ID)).thenReturn(activeAdmin());
        when(permissionService.permsOf(ADMIN_ID)).thenReturn(Set.of("*"));

        assertTrue(interceptor.preHandle(request("DELETE", ADMIN_PATH, adminToken(ADMIN_ID, 0)),
                response, handler(Endpoints.class, "deleteUser")));
        assertTrue(interceptor.preHandle(request("GET", "/api/admin/roles", adminToken(ADMIN_ID, 0)),
                response, handler(RoleEndpoints.class, "listRoles")));
    }

    @Test
    void classLevelAnnotationAppliesToAllMethods() throws Exception {
        when(sysUserMapper.selectById(ADMIN_ID)).thenReturn(activeAdmin());
        when(permissionService.permsOf(ADMIN_ID)).thenReturn(Set.of("user:list"));

        attempting(request("GET", "/api/admin/roles", adminToken(ADMIN_ID, 0)),
                handler(RoleEndpoints.class, "listRoles"));
        assertDenied(403, "无权限: role:list");
    }

    // ────────────────────────── 会员域 ──────────────────────────

    @Test
    void validMemberTokenPopulatesFlatIdentityWithoutPermissions() throws Exception {
        when(memberUserMapper.selectById(9L)).thenReturn(member(9L, 1));

        assertTrue(interceptor.preHandle(request("GET", MEMBER_PATH, memberToken(9L)), response,
                handler(Endpoints.class, "open")));

        AuthContext.Principal principal = AuthContext.get();
        assertEquals(9L, principal.userId());
        assertEquals("会员", principal.username());
        assertEquals(Domain.MEMBER, principal.domain());
        assertEquals(Set.of(), principal.perms(), "会员域没有 RBAC");
        verifyNoPermissionLookup();
    }

    @Test
    void memberPermissionAnnotationIsNotEvaluated() throws Exception {
        // 即使 handler 上带了 @RequiresPermission，会员域也没有权限点概念：只校验账号可用
        when(memberUserMapper.selectById(9L)).thenReturn(member(9L, 1));

        assertTrue(interceptor.preHandle(request("GET", MEMBER_PATH, memberToken(9L)), response,
                handler(Endpoints.class, "deleteUser")));
        verifyNoPermissionLookup();
    }

    @Test
    void unknownOrDisabledMemberIsRejected() throws Exception {
        when(memberUserMapper.selectById(9L)).thenReturn(null);
        attempting(request("GET", MEMBER_PATH, memberToken(9L)), handler(Endpoints.class, "open"));
        assertDenied(401, "账号不可用");

        when(memberUserMapper.selectById(9L)).thenReturn(member(9L, 0));
        attempting(request("GET", MEMBER_PATH, memberToken(9L)), handler(Endpoints.class, "open"));
        assertDenied(401, "账号不可用");
    }

    // ────────────────────────── 文案 ──────────────────────────

    @Test
    void rejectionsFollowRequestLanguage() throws Exception {
        attempting(request("GET", ADMIN_PATH, null), handler(Endpoints.class, "open"));
        assertDenied(401, "未登录");

        LocaleContextHolder.setLocale(Locale.ENGLISH);
        attempting(request("GET", ADMIN_PATH, null), handler(Endpoints.class, "open"));
        assertDenied(401, "Not signed in");

        attempting(request("GET", ADMIN_PATH, memberToken(9L)), handler(Endpoints.class, "open"));
        assertDenied(401, "Token domain mismatch");

        when(sysUserMapper.selectById(ADMIN_ID)).thenReturn(activeAdmin());
        when(permissionService.permsOf(ADMIN_ID)).thenReturn(Set.of());
        attempting(request("DELETE", ADMIN_PATH, adminToken(ADMIN_ID, 0)), handler(Endpoints.class, "deleteUser"));
        assertDenied(403, "Permission denied: user:delete");
    }
}
