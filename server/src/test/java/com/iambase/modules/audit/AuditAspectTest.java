package com.iambase.modules.audit;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import org.springframework.mock.web.MockHttpServletResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.iambase.common.BizException;
import com.iambase.modules.system.entity.SysAuditLog;
import com.iambase.modules.system.mapper.SysAuditLogMapper;
import com.iambase.security.AuthContext;
import com.iambase.security.Domain;
import org.aspectj.lang.ProceedingJoinPoint;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** @AuditLog 切面：成功 / 失败都落库，入参里的敏感字段脱敏，审计自身出错不影响业务 */
@ExtendWith(MockitoExtension.class)
class AuditAspectTest {

    /** 取一个真实的 @AuditLog 注解实例 */
    @SuppressWarnings("unused")
    static class Sample {
        @AuditLog(module = "用户管理", action = "创建用户")
        void create() {}

        @AuditLog(module = "角色管理", action = "创建角色", unmasked = "code")
        void createRole() {}
    }

    record RoleReq(String code, String name, String smsCode) {}

    record UserReq(String username, String password, String refreshToken) {}

    /** Jackson 无法序列化的入参：getter 抛异常 */
    static class Boom {
        public String getValue() {
            throw new IllegalStateException("boom");
        }
    }

    private static AuditLog annotation() throws NoSuchMethodException {
        Method method = Sample.class.getDeclaredMethod("create");
        return method.getAnnotation(AuditLog.class);
    }

    @Mock
    private SysAuditLogMapper auditLogMapper;
    @Mock
    private ProceedingJoinPoint pjp;

    private AuditAspect aspect;

    @BeforeEach
    void setUp() {
        aspect = new AuditAspect(auditLogMapper, new ObjectMapper());
    }

    @AfterEach
    void cleanUp() {
        AuthContext.clear();
        RequestContextHolder.resetRequestAttributes();
    }

    private SysAuditLog saved() {
        ArgumentCaptor<SysAuditLog> captor = ArgumentCaptor.forClass(SysAuditLog.class);
        verify(auditLogMapper).insert(captor.capture());
        return captor.getValue();
    }

    @Test
    void successfulCallIsRecordedWithPrincipalAndRequest() throws Throwable {
        AuthContext.set(new AuthContext.Principal(2L, "ops", Domain.ADMIN, Set.of("user:create")));
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/admin/users");
        request.addHeader("X-Forwarded-For", "203.0.113.7, 10.0.0.1");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        when(pjp.proceed()).thenReturn("ok");
        when(pjp.getArgs()).thenReturn(new Object[]{new UserReq("ops", null, null)});

        Object result = aspect.around(pjp, annotation());

        assertEquals("ok", result);
        SysAuditLog log = saved();
        assertEquals("用户管理", log.getModule());
        assertEquals("创建用户", log.getAction());
        assertEquals(1, log.getStatus());
        assertEquals(2L, log.getUserId());
        assertEquals("ops", log.getUsername());
        assertEquals("POST", log.getMethod());
        assertEquals("/api/admin/users", log.getUri());
        assertEquals("10.0.0.1", log.getIp()); // 取最近一跳代理追加的地址
        assertEquals("[{\"username\":\"ops\",\"password\":\"***\",\"refreshToken\":\"***\"}]", log.getDetail());
    }

    @Test
    void failedCallRecordsFailureAndRethrowsTheSameException() throws Throwable {
        AuthContext.set(new AuthContext.Principal(2L, "ops", Domain.ADMIN, Set.of()));
        BizException failure = new BizException("用户名已存在", "user.duplicateUsername");
        when(pjp.proceed()).thenThrow(failure);
        when(pjp.getArgs()).thenReturn(new Object[]{new UserReq("ops", null, null)});

        BizException thrown = assertThrows(BizException.class, () -> aspect.around(pjp, annotation()));

        assertSame(failure, thrown, "异常必须原样抛出，由统一出口写响应");
        SysAuditLog log = saved();
        assertEquals(0, log.getStatus());
        assertEquals(2L, log.getUserId());
        assertEquals("[{\"username\":\"ops\",\"password\":\"***\",\"refreshToken\":\"***\"}] | error: 用户名已存在",
                log.getDetail());
    }

    @Test
    void failureWithoutMessageHasNoErrorSuffix() throws Throwable {
        when(pjp.proceed()).thenThrow(new IllegalStateException());
        when(pjp.getArgs()).thenReturn(new Object[]{"x"});

        assertThrows(IllegalStateException.class, () -> aspect.around(pjp, annotation()));

        assertEquals(0, saved().getStatus());
        assertEquals("[\"x\"]", saved().getDetail());
    }

    private String detailOf(Object arg) throws Throwable {
        when(pjp.proceed()).thenReturn(null);
        when(pjp.getArgs()).thenReturn(new Object[]{arg});
        aspect.around(pjp, annotation());
        return saved().getDetail();
    }

    private static Map<String, Object> body(Object... keyValues) {
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            body.put((String) keyValues[i], keyValues[i + 1]);
        }
        return body;
    }

    private static int countOf(String text, String part) {
        return text.split(java.util.regex.Pattern.quote(part), -1).length - 1;
    }

    @Test
    void sensitiveFieldsAreMaskedWhateverTheirNamingStyle() throws Throwable {
        String detail = detailOf(body(
                "username", "ops",
                "password", "New#Pass1",
                "newPassword", "New#Pass1",
                "token", "tok-123",
                "refreshToken", "ref-123",
                "clientSecret", "sec-123",
                "smsCode", "9",
                "ACCESS_TOKEN", "up-123"));

        for (String secret : List.of("tok-123", "ref-123", "sec-123", "up-123")) {
            assertFalse(detail.contains(secret), detail);
        }
        assertTrue(detail.contains("\"username\":\"ops\""), "普通字段原样保留: " + detail);
        assertEquals(7, countOf(detail, "\":\"***\""), detail);
    }

    @Test
    void nonStringSecretsAreMaskedToo() throws Throwable {
        // 验证码、PIN 这类敏感值经常是数字；只认「字符串值」的脱敏会原样放过去
        String detail = detailOf(body("code", 482913, "sms_code", 482913L, "enabled", true, "attempts", 3));

        assertEquals("[{\"code\":\"***\",\"sms_code\":\"***\",\"enabled\":true,\"attempts\":3}]", detail);
    }

    @Test
    void nestedAndArrayedSecretsAreMasked() throws Throwable {
        String detail = detailOf(body(
                "user", Map.of("password", "nested-secret", "nickname", "小明"),
                "items", List.of(Map.of("secret", "arr-secret"), Map.of("name", "plain"))));

        assertFalse(detail.contains("nested-secret"), detail);
        assertFalse(detail.contains("arr-secret"), detail);
        assertTrue(detail.contains("\"nickname\":\"小明\""), detail);
        assertTrue(detail.contains("\"name\":\"plain\""), detail);
    }

    @Test
    void maskingMatchesBySubstringAndDefaultsToMasking() throws Throwable {
        // 按子串匹配：encode / decoder 这类只是「拼写里带 code」的字段也会被脱敏——宁可多脱，不可漏脱
        String detail = detailOf(body("encode", "plain-value", "decoder", "another", "userName", "ops"));

        assertFalse(detail.contains("plain-value") || detail.contains("another"), detail);
        assertTrue(detail.contains("\"userName\":\"ops\""), detail);
    }

    @Test
    void ordinaryFieldsAreNotTouchedByMasking() throws Throwable {
        String detail = detailOf(body("userName", "ops", "nickname", "小明", "email", "ops@example.com"));

        assertEquals("[{\"userName\":\"ops\",\"nickname\":\"小明\",\"email\":\"ops@example.com\"}]", detail);
    }

    @Test
    void worksOutsideAWebRequestOrLogin() throws Throwable {
        when(pjp.proceed()).thenReturn(null);
        when(pjp.getArgs()).thenReturn(new Object[]{7L});

        assertDoesNotThrow(() -> aspect.around(pjp, annotation()));

        SysAuditLog log = saved();
        assertNull(log.getUserId());
        assertNull(log.getUsername());
        assertNull(log.getMethod());
        assertNull(log.getUri());
        assertEquals(1, log.getStatus());
        assertEquals("[7]", log.getDetail());
    }

    @Test
    void nullArgumentsAreSkipped() throws Throwable {
        when(pjp.proceed()).thenReturn(null);
        when(pjp.getArgs()).thenReturn(new Object[]{null, "abc", null});

        aspect.around(pjp, annotation());

        assertEquals("[\"abc\"]", saved().getDetail());
    }

    @Test
    void detailIsCappedAtThousandCharacters() throws Throwable {
        when(pjp.proceed()).thenReturn(null);
        when(pjp.getArgs()).thenReturn(new Object[]{"x".repeat(5000)});

        aspect.around(pjp, annotation());

        assertEquals(1000, saved().getDetail().length());
    }

    @Test
    void unserializableArgumentFallsBackToItsClassName() throws Throwable {
        when(pjp.proceed()).thenReturn(null);
        when(pjp.getArgs()).thenReturn(new Object[]{new Boom(), "ok"});

        aspect.around(pjp, annotation());

        assertEquals("[Boom,\"ok\"]", saved().getDetail());
    }

    @Test
    void auditWriteFailureNeverBreaksTheBusinessCall() throws Throwable {
        when(pjp.proceed()).thenReturn("done");
        when(pjp.getArgs()).thenReturn(new Object[0]);
        when(auditLogMapper.insert(any(SysAuditLog.class))).thenThrow(new RuntimeException("db down"));

        assertEquals("done", aspect.around(pjp, annotation()));
    }

    // ────────────────────────── 请求对象不入审计 / 按接口放行字段 ──────────────────────────

    @Test
    void servletRequestAndResponseObjectsAreNeverSerializedIntoTheDetail() throws Throwable {
        // 请求对象一旦被序列化，请求头（含 Authorization）和全部查询参数都会进审计明细，还可能顺带创建会话
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/admin/users");
        request.addHeader("Authorization", "Bearer secret-token-value");
        request.setParameter("password", "hunter2");
        request.setQueryString("password=hunter2&x=1");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        when(pjp.proceed()).thenReturn("ok");
        when(pjp.getArgs()).thenReturn(new Object[]{new UserReq("ops", "pw", null), request, new MockHttpServletResponse()});

        aspect.around(pjp, annotation());

        String detail = saved().getDetail();
        assertFalse(detail.contains("secret-token-value"), detail);
        assertFalse(detail.contains("hunter2"), detail);
        assertFalse(detail.contains("QueryString"), detail);
        assertTrue(detail.contains("MockHttpServletRequest") && detail.contains("MockHttpServletResponse"), detail);
    }

    private static AuditLog roleAnnotation() throws NoSuchMethodException {
        return Sample.class.getDeclaredMethod("createRole").getAnnotation(AuditLog.class);
    }

    @Test
    void anEndpointMayRecordAFieldThatIsNotACredential() throws Throwable {
        // 角色编码不是凭据：审计要能回答「建的是哪个角色」
        when(pjp.proceed()).thenReturn("ok");
        when(pjp.getArgs()).thenReturn(new Object[]{new RoleReq("auditor", "审计员", "482913")});

        aspect.around(pjp, roleAnnotation());

        String detail = saved().getDetail();
        assertTrue(detail.contains("\"code\":\"auditor\""), detail);
        assertTrue(detail.contains("\"smsCode\":\"***\""), detail); // 只放行完全同名的字段
    }

    @Test
    void unmaskingIsOptInPerEndpoint() throws Throwable {
        // 没声明 unmasked 的接口照旧脱敏
        when(pjp.proceed()).thenReturn("ok");
        when(pjp.getArgs()).thenReturn(new Object[]{new RoleReq("auditor", "审计员", null)});

        aspect.around(pjp, annotation());

        assertTrue(saved().getDetail().contains("\"code\":\"***\""));
    }
}
