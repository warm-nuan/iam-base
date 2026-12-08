package com.iambase.config;

import com.iambase.security.AuthInterceptor;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.handler.MappedInterceptor;
import org.springframework.web.util.ServletRequestPathUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 认证拦截器的路径规则：/api/admin/** 与 /api/member/** 全量拦截，
 * 仅登录 / 注册 / 刷新 / 登出 / 发短信这些「本来就没有 access token」的入口放行。
 */
class WebConfigTest {

    private static MappedInterceptor interceptor() {
        InterceptorRegistry registry = new InterceptorRegistry();
        new WebConfig(Mockito.mock(AuthInterceptor.class)).addInterceptors(registry);
        @SuppressWarnings("unchecked")
        List<Object> interceptors =
                (List<Object>) ReflectionTestUtils.invokeMethod(registry, "getInterceptors");
        assertEquals(1, interceptors.size());
        return (MappedInterceptor) interceptors.get(0);
    }

    private static boolean intercepts(String method, String uri) {
        var request = new org.springframework.mock.web.MockHttpServletRequest(method, uri);
        ServletRequestPathUtils.parseAndCache(request);
        return interceptor().matches(request);
    }

    @Test
    void coversBothIdentityDomains() {
        MappedInterceptor mapped = interceptor();
        assertArrayEquals(new String[]{"/api/admin/**", "/api/member/**"},
                mapped.getIncludePathPatterns());
    }

    @Test
    void publicEntryPointsSkipAuthentication() {
        assertFalse(intercepts("POST", "/api/admin/auth/login"));
        assertFalse(intercepts("POST", "/api/admin/auth/refresh"));
        assertFalse(intercepts("POST", "/api/admin/auth/logout"));
        assertFalse(intercepts("POST", "/api/member/auth/register"));
        assertFalse(intercepts("POST", "/api/member/auth/sms/send"));
        assertFalse(intercepts("POST", "/api/member/auth/login/password"));
        assertFalse(intercepts("POST", "/api/member/auth/login/sms"));
        assertFalse(intercepts("POST", "/api/member/auth/login/wechat"));
        assertFalse(intercepts("POST", "/api/member/auth/refresh"));
        assertFalse(intercepts("POST", "/api/member/auth/logout"));
    }

    @Test
    void authenticatedEndpointsAreIntercepted() {
        assertTrue(intercepts("GET", "/api/admin/auth/me"));
        assertTrue(intercepts("GET", "/api/admin/auth/menus"));
        assertTrue(intercepts("PUT", "/api/admin/auth/profile"));
        assertTrue(intercepts("PUT", "/api/admin/auth/password"));
        assertTrue(intercepts("GET", "/api/admin/users"));
        assertTrue(intercepts("DELETE", "/api/admin/users/9"));
        assertTrue(intercepts("GET", "/api/admin/members/9/logs"));
        assertTrue(intercepts("GET", "/api/member/auth/me"));
    }

    @Test
    void exclusionsDoNotWidenBeyondTheirExactPath() {
        // 放行的是具体路径，不是 /api/admin/auth/** 这类前缀
        assertTrue(intercepts("POST", "/api/admin/auth/login/all"));
        assertTrue(intercepts("POST", "/api/member/auth/loginx"));
        // 放行规则只看路径不看方法
        assertFalse(intercepts("GET", "/api/admin/auth/login"));
    }

    @Test
    void pathsOutsideTheTwoDomainsAreNotIntercepted() {
        assertFalse(intercepts("GET", "/api/captcha/slide"));
        assertFalse(intercepts("POST", "/api/permissions/check"));
        assertFalse(intercepts("GET", "/.well-known/jwks.json"));
        assertFalse(intercepts("GET", "/actuator/health"));
    }

    // ────────────────────────── CORS ──────────────────────────

    @SuppressWarnings("unchecked")
    private static CorsConfiguration corsFor(IamProperties props) {
        CorsRegistry registry = new CorsRegistry();
        new WebConfig(Mockito.mock(AuthInterceptor.class), props).addCorsMappings(registry);
        Map<String, CorsConfiguration> configurations =
                (Map<String, CorsConfiguration>) ReflectionTestUtils.invokeMethod(registry, "getCorsConfigurations");
        assertEquals(1, configurations.size());
        return configurations.get("/**");
    }

    @Test
    void corsIsOpenByDefaultButNeverAllowsTrace() {
        // 认证走 Authorization 头、不用 cookie，跨站页面拿不到 token：来源默认放开
        CorsConfiguration cors = corsFor(new IamProperties());

        assertEquals(List.of("*"), cors.getAllowedOriginPatterns());
        assertEquals(java.util.Set.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"),
                new java.util.HashSet<>(cors.getAllowedMethods()));
        assertEquals(List.of("*"), cors.getAllowedHeaders());
        assertEquals(3600L, cors.getMaxAge());
    }

    @Test
    void corsOriginsCanBeNarrowedThroughConfiguration() {
        IamProperties props = new IamProperties();
        props.getCors().setAllowedOriginPatterns(List.of("https://console.example.com", "https://*.example.org"));

        assertEquals(List.of("https://console.example.com", "https://*.example.org"),
                corsFor(props).getAllowedOriginPatterns());
    }
}
