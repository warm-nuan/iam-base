package com.iambase.common;

import com.iambase.testutil.TestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.core.MethodParameter;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.http.HttpMethod;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.MethodArgumentNotValidException;

import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 统一异常出口：业务失败 HTTP 200 + R.code，文案按请求语言解析 */
class GlobalExceptionHandlerTest {

    /** 模拟一个带 @Valid 入参的控制器方法 */
    @SuppressWarnings("unused")
    static class Sample {
        record Req(String username, String password) {}

        void handle(Req req) {}
    }

    private static final HttpMessageNotReadableException UNREADABLE = new HttpMessageNotReadableException(
            "bad json", new IllegalArgumentException(),
            new MockHttpInputMessage("{}".getBytes(java.nio.charset.StandardCharsets.UTF_8)));

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler(TestSupport.messages());

    // 本类直接调处理器、没有 DispatcherServlet 定下的请求语言：按生产默认语言起算，不随机器语言变
    @BeforeEach
    void useDefaultLocale() {
        LocaleContextHolder.setLocale(TestSupport.defaultLocale());
    }

    @AfterEach
    void resetLocale() {
        LocaleContextHolder.resetLocaleContext();
    }

    @Test
    void bizExceptionResolvedPerRequestLanguage() {
        BizException e = new BizException(401, "未登录", "auth.unauthenticated");

        LocaleContextHolder.setLocale(Locale.SIMPLIFIED_CHINESE);
        R<Void> zh = handler.handleBiz(e);
        assertEquals(401, zh.code());
        assertEquals("未登录", zh.msg());

        LocaleContextHolder.setLocale(Locale.ENGLISH);
        R<Void> en = handler.handleBiz(e);
        assertEquals(401, en.code());
        assertEquals("Not signed in", en.msg());
    }

    @Test
    void bizExceptionWithoutKeyKeepsChineseLiteral() {
        LocaleContextHolder.setLocale(Locale.ENGLISH);
        R<Void> r = handler.handleBiz(new BizException("用户名已存在"));
        assertEquals(400, r.code());
        assertEquals("用户名已存在", r.msg());
    }

    @Test
    void bizExceptionArgsAreInterpolated() {
        LocaleContextHolder.setLocale(Locale.ENGLISH);
        R<Void> r = handler.handleBiz(new BizException(403, "无权限: user:delete",
                "auth.noPermission", "user:delete"));
        assertEquals(403, r.code());
        assertEquals("Permission denied: user:delete", r.msg());
    }

    @Test
    void fieldValidationErrorReturnsFirstFieldError() throws Exception {
        MethodParameter parameter =
                new MethodParameter(Sample.class.getDeclaredMethod("handle", Sample.Req.class), 0);
        BeanPropertyBindingResult errors = new BeanPropertyBindingResult(
                new Sample.Req("", "x"), "req");
        errors.addError(new FieldError("req", "password", "不能为空"));
        errors.addError(new FieldError("req", "username", "不能为空"));

        R<Void> r = handler.handleValid(new MethodArgumentNotValidException(parameter, errors));

        assertEquals(400, r.code());
        // 取第一个字段错误，拼成「字段名 + 校验消息」
        assertEquals("password 不能为空", r.msg());
    }

    @Test
    void validationWithoutFieldErrorsFallsBackToGenericMessage() throws Exception {
        MethodParameter parameter =
                new MethodParameter(Sample.class.getDeclaredMethod("handle", Sample.Req.class), 0);
        BeanPropertyBindingResult errors = new BeanPropertyBindingResult(
                new Sample.Req("a", "b"), "req");
        errors.addError(new ObjectError("req", "跨字段校验失败"));

        R<Void> r = handler.handleValid(new MethodArgumentNotValidException(parameter, errors));

        assertEquals(400, r.code());
        assertEquals("参数错误", r.msg());
    }

    @Test
    void unreadableBodyIsLocalized() {
        LocaleContextHolder.setLocale(Locale.SIMPLIFIED_CHINESE);
        assertEquals("请求体格式错误",
                handler.handleUnreadable(new HttpMessageNotReadableException("bad json",
                        new IllegalArgumentException())).msg());

        LocaleContextHolder.setLocale(Locale.ENGLISH);
        R<Void> en = handler.handleUnreadable(UNREADABLE);
        assertEquals(400, en.code());
        assertEquals("Malformed request body", en.msg());
    }

    @Test
    void unexpectedExceptionBecomesAFixedLocalized500() {
        // 异常 message 里可能是 SQL 报错、表列名、mapper 路径：只进服务端日志，不回给调用方
        IllegalStateException boom = new IllegalStateException(
                "SELECT * FROM sys_user WHERE password_hash = 'x' (mapper: SysUserMapper.xml)");
        LocaleContextHolder.setLocale(Locale.ENGLISH);
        R<Void> en = handler.handleOther(boom);
        assertEquals(500, en.code());
        assertEquals("Internal error, please try again later", en.msg());

        LocaleContextHolder.setLocale(Locale.SIMPLIFIED_CHINESE);
        R<Void> zh = handler.handleOther(boom);
        assertEquals(500, zh.code());
        assertEquals("系统异常，请稍后重试", zh.msg());
    }

    @Test
    void malformedFrameworkRequestsBecomeAGeneric400() {
        // 框架异常的 message 带着内部细节（路由模式、转换器类名），不透给调用方
        List<Exception> clientErrors = List.of(
                new HttpRequestMethodNotSupportedException("PATCH"),
                new MissingServletRequestParameterException("id", "Long"),
                new HttpMediaTypeNotSupportedException("text/plain"),
                new HttpMediaTypeNotAcceptableException("text/csv"),
                new AsyncRequestNotUsableException("client went away", null));

        for (Exception e : clientErrors) {
            R<Void> zh = handler.handleBadRequest(e);
            assertEquals(400, zh.code(), e.getClass().getSimpleName());
            assertEquals("请求不合法", zh.msg());

            LocaleContextHolder.setLocale(Locale.ENGLISH);
            assertEquals("Invalid request", handler.handleBadRequest(e).msg());
            LocaleContextHolder.setLocale(Locale.SIMPLIFIED_CHINESE);
        }
    }

    @Test
    void unknownRoutesBecomeA404WithoutEchoingThePattern() {
        R<Void> r = handler.handleNotFound(new NoResourceFoundException(HttpMethod.GET, "/api/admin/../../etc/passwd"));

        assertEquals(404, r.code());
        assertEquals("接口不存在", r.msg());
        LocaleContextHolder.setLocale(Locale.ENGLISH);
        assertEquals("No such endpoint", handler.handleNotFound(new NoHandlerFoundException("GET", "/nope", null)).msg());
    }

    @Test
    void duplicateKeyBecomesA400WithoutLeakingTheConstraint() {
        R<Void> r = handler.handleDuplicate(
                new DuplicateKeyException("Duplicate entry 'ops' for key 'sys_user.username_unique'"));

        assertEquals(400, r.code());
        assertEquals("数据已存在，请刷新后重试", r.msg());
    }

    @Test
    void aDisconnectedClientIsNotReportedAsABug() {
        R<Void> r = handler.handleClientGone(new AsyncRequestNotUsableException("gone", null));

        assertEquals(500, r.code());
        assertEquals("系统异常，请稍后重试", r.msg());
    }
}
