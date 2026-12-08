package com.iambase.modules.member.controller;

import com.iambase.common.BizException;
import com.iambase.common.ApiCodes;
import com.iambase.modules.captcha.SlideCaptchaService;
import com.iambase.modules.member.entity.MemberAuth;
import com.iambase.modules.member.entity.MemberUser;
import com.iambase.modules.member.service.MemberAuthService;
import com.iambase.modules.member.sms.SmsCodeService;
import com.iambase.security.AuthContext;
import com.iambase.security.Domain;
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

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 会员域认证接口：注册 / 发短信 / 三种登录 / 刷新 / 登出 / 当前会员 */
@ExtendWith(MockitoExtension.class)
class MemberAuthControllerTest {

    private static final String BASE = "/api/member/auth";
    private static final String PHONE = "13800000000";
    private static final String CAPTCHA = "\"captcha\":{\"captchaId\":\"c1\",\"offset\":120,\"costMillis\":400}";

    @Mock
    private MemberAuthService authService;
    @Mock
    private SmsCodeService smsCodeService;
    @Mock
    private SlideCaptchaService captchaService;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = ControllerTestSupport.mockMvc(new MemberAuthController(authService, smsCodeService, captchaService));
    }

    @AfterEach
    void cleanUp() {
        AuthContext.clear();
    }

    private static MemberUser member() {
        MemberUser member = new MemberUser();
        member.setId(9L);
        member.setNickname("小明");
        member.setStatus(1);
        return member;
    }

    private static MemberAuth phoneAuth() {
        MemberAuth auth = new MemberAuth();
        auth.setId(3L);
        auth.setMemberId(9L);
        auth.setIdentityType("phone");
        auth.setIdentifier(PHONE);
        auth.setCredential("$2a$10$abcdefghijklmnopqrstuv");
        return auth;
    }

    /** 每个用例只用到其中一两个入口：按 lenient 桩，避免严格模式报「未使用的桩」 */
    private void stubTokens() {
        MemberAuthService.MemberTokens tokens = new MemberAuthService.MemberTokens("at", "rt", member());
        lenient().when(authService.register(any(), any(), any(), any(), any(), any())).thenReturn(tokens);
        lenient().when(authService.loginSms(any(), any(), any(), any())).thenReturn(tokens);
        lenient().when(authService.loginPassword(any(), any(), any(), any(), any())).thenReturn(tokens);
        lenient().when(authService.loginWechat(any(), any(), any())).thenReturn(tokens);
        lenient().when(authService.refresh(any())).thenReturn(tokens);
    }

    private void assertValidationRejected(String path, String body, String messagePart) throws Exception {
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.msg").value(containsString(messagePart)));
    }

    // ────────────────────────── 注册 ──────────────────────────

    @Test
    void registerPassesTheVerifiedPhoneAndTheClientContext() throws Exception {
        stubTokens();

        mvc.perform(post(BASE + "/register").contentType(MediaType.APPLICATION_JSON)
                        .header("User-Agent", "MiniProgram/1.0")
                        .header("X-Forwarded-For", "203.0.113.7, 10.0.0.1")
                        .content("{\"phone\":\"" + PHONE + "\",\"code\":\"123456\","
                                + "\"password\":\"pw123456\",\"nickname\":\"小明\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.accessToken").value("at"))
                .andExpect(jsonPath("$.data.refreshToken").value("rt"))
                .andExpect(jsonPath("$.data.member.nickname").value("小明"));

        verify(authService).register(PHONE, "123456", "pw123456", "小明", "10.0.0.1", "MiniProgram/1.0");
    }

    @Test
    void registerNeedsAWellFormedPhoneCodeAndPassword() throws Exception {
        // 注册不带验证码 = 可以用别人的手机号抢先注册，必须在入参层就拦住
        assertValidationRejected(BASE + "/register",
                "{\"phone\":\"" + PHONE + "\",\"password\":\"pw123456\"}", "code");
        assertValidationRejected(BASE + "/register",
                "{\"phone\":\"12800000000\",\"code\":\"123456\",\"password\":\"pw123456\"}", "手机号格式不正确");
        assertValidationRejected(BASE + "/register",
                "{\"phone\":\"" + PHONE + "\",\"code\":\"12345\",\"password\":\"pw123456\"}", "验证码为6位数字");
        assertValidationRejected(BASE + "/register",
                "{\"phone\":\"" + PHONE + "\",\"code\":\"abc123\",\"password\":\"pw123456\"}", "验证码为6位数字");
        assertValidationRejected(BASE + "/register",
                "{\"phone\":\"" + PHONE + "\",\"code\":\"123456\",\"password\":\"123\"}", "密码长度6-32位");
        assertValidationRejected(BASE + "/register",
                "{\"phone\":\"" + PHONE + "\",\"code\":\"123456\",\"password\":\"pw123456\","
                        + "\"nickname\":\"" + "n".repeat(65) + "\"}", "昵称最长64字符");

        verify(authService, never()).register(any(), any(), any(), any(), any(), any());
    }

    @Test
    void aWrongSmsCodeSurfacesTheBusinessError() throws Exception {
        when(authService.register(any(), any(), any(), any(), any(), any()))
                .thenThrow(new BizException("验证码错误或已过期", "sms.codeInvalid"));

        mvc.perform(post(BASE + "/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + PHONE + "\",\"code\":\"000000\",\"password\":\"pw123456\"}"))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.msg").value("验证码错误或已过期"));
    }

    // ────────────────────────── 发短信 ──────────────────────────

    @Test
    void smsIsOnlySentAfterTheSlideCaptchaPasses() throws Exception {
        // 先验滑块再发短信，防止短信轰炸
        doThrow(new BizException(ApiCodes.CAPTCHA_INVALID, "滑块验证未通过，请重新拖动", "captcha.invalid"))
                .when(captchaService).verify(any());

        mvc.perform(post(BASE + "/sms/send").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + PHONE + "\"," + CAPTCHA + "}"))
                .andExpect(jsonPath("$.code").value(ApiCodes.CAPTCHA_INVALID))
                .andExpect(jsonPath("$.msg").value("滑块验证未通过，请重新拖动"));

        verify(smsCodeService, never()).send(any());
    }

    @Test
    void theCaptchaAttemptIsForwardedVerbatim() throws Exception {
        when(smsCodeService.send(PHONE)).thenReturn(null);

        mvc.perform(post(BASE + "/sms/send").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + PHONE + "\"," + CAPTCHA + "}"))
                .andExpect(status().isOk());

        verify(captchaService).verify(new SlideCaptchaService.Attempt("c1", 120, 400L));
        verify(smsCodeService).send(PHONE);
    }

    @Test
    void theCodeIsEchoedOnlyWhenTheDevSwitchIsOn() throws Exception {
        when(smsCodeService.send(PHONE)).thenReturn(null);
        mvc.perform(post(BASE + "/sms/send").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + PHONE + "\"," + CAPTCHA + "}"))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.code").doesNotExist());

        when(smsCodeService.send(PHONE)).thenReturn("482913");
        mvc.perform(post(BASE + "/sms/send").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + PHONE + "\"," + CAPTCHA + "}"))
                .andExpect(jsonPath("$.data.code").value("482913"));
    }

    @Test
    void smsEndpointsRejectMalformedPhones() throws Exception {
        assertValidationRejected(BASE + "/sms/send",
                "{\"phone\":\"+8613800000000\"," + CAPTCHA + "}", "手机号格式不正确");
        assertValidationRejected(BASE + "/login/sms",
                "{\"phone\":\"" + PHONE + "\",\"code\":\"12345\"}", "验证码为6位数字");

        verify(captchaService, never()).verify(any());
        verify(smsCodeService, never()).send(any());
        verify(authService, never()).loginSms(any(), any(), any(), any());
    }

    // ────────────────────────── 登录 ──────────────────────────

    @Test
    void theThreeLoginRoutesDelegateWithTheClientContext() throws Exception {
        stubTokens();

        mvc.perform(post(BASE + "/login/sms").contentType(MediaType.APPLICATION_JSON)
                        .header("User-Agent", "ua")
                        .content("{\"phone\":\"" + PHONE + "\",\"code\":\"123456\"}"))
                .andExpect(jsonPath("$.data.accessToken").value("at"));
        mvc.perform(post(BASE + "/login/password").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"" + PHONE + "\",\"password\":\"pw123456\"," + CAPTCHA + "}"))
                .andExpect(jsonPath("$.data.accessToken").value("at"));
        mvc.perform(post(BASE + "/login/wechat").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"wx-code\"}"))
                .andExpect(jsonPath("$.data.accessToken").value("at"));

        verify(authService).loginSms(PHONE, "123456", "127.0.0.1", "ua");
        verify(authService).loginPassword(PHONE, "pw123456", "127.0.0.1", null,
                new SlideCaptchaService.Attempt("c1", 120, 400L));
        verify(authService).loginWechat("wx-code", "127.0.0.1", null);
    }

    @Test
    void passwordLoginInputIsBounded() throws Exception {
        assertValidationRejected(BASE + "/login/password",
                "{\"identifier\":\"\",\"password\":\"pw123456\"}", "identifier");
        assertValidationRejected(BASE + "/login/password",
                "{\"identifier\":\"" + PHONE + "\",\"password\":\"" + "p".repeat(73) + "\"}", "密码最长72字符");
        assertValidationRejected(BASE + "/login/wechat", "{\"code\":\"  \"}", "code");

        verify(authService, never()).loginPassword(any(), any(), any(), any(), any());
        verify(authService, never()).loginWechat(any(), any(), any());
    }

    // ────────────────────────── 刷新 / 登出 ──────────────────────────

    @Test
    void refreshAndLogoutDelegateToTheService() throws Exception {
        stubTokens();

        mvc.perform(post(BASE + "/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"rt\"}"))
                .andExpect(jsonPath("$.data.refreshToken").value("rt"));
        mvc.perform(post(BASE + "/logout").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"rt\"}"))
                .andExpect(jsonPath("$.code").value(0));
        mvc.perform(post(BASE + "/logout"))
                .andExpect(jsonPath("$.code").value(0));
        mvc.perform(post(BASE + "/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + "r".repeat(65) + "\"}"))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.msg").value("refreshToken 长度不正确"));

        verify(authService).refresh("rt");
        verify(authService).logout("rt");
    }

    // ────────────────────────── 当前会员 ──────────────────────────

    @Test
    void meNeedsAMemberPrincipal() throws Exception {
        mvc.perform(get(BASE + "/me"))
                .andExpect(jsonPath("$.code").value(401))
                .andExpect(jsonPath("$.msg").value("未登录"));

        // 管理域的 Principal 不能读会员接口（两域的用户 id 是两套序列）
        AuthContext.set(new AuthContext.Principal(9L, "ops", Domain.ADMIN, Set.of("*")));
        mvc.perform(get(BASE + "/me"))
                .andExpect(jsonPath("$.code").value(401));

        verify(authService, never()).requireMember(anyLong());
        verify(authService, never()).authsOf(anyLong());
    }

    @Test
    void meReturnsTheMemberAndIdentitiesWithoutCredentials() throws Exception {
        AuthContext.set(new AuthContext.Principal(9L, "小明", Domain.MEMBER, Set.of()));
        when(authService.requireMember(9L)).thenReturn(member());
        when(authService.authsOf(9L)).thenReturn(List.of(phoneAuth()));

        mvc.perform(get(BASE + "/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.member.nickname").value("小明"))
                .andExpect(jsonPath("$.data.auths[0].identityType").value("phone"))
                .andExpect(jsonPath("$.data.auths[0].identifier").value(PHONE))
                .andExpect(jsonPath("$.data.auths[0].credential").doesNotExist()); // 口令哈希永不出接口
    }
}
