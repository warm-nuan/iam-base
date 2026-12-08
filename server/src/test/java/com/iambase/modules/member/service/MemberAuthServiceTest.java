package com.iambase.modules.member.service;

import com.iambase.common.ApiCodes;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.iambase.common.BizException;
import com.iambase.config.IamProperties;
import com.iambase.modules.captcha.SlideCaptchaService;
import com.iambase.modules.member.entity.MemberAuth;
import com.iambase.modules.member.entity.MemberLoginLog;
import com.iambase.modules.member.entity.MemberUser;
import com.iambase.modules.member.mapper.MemberAuthMapper;
import com.iambase.modules.member.mapper.MemberLoginLogMapper;
import com.iambase.modules.member.mapper.MemberUserMapper;
import com.iambase.modules.member.sms.SmsCodeService;
import com.iambase.modules.member.wechat.WeChatClient;
import com.iambase.security.Domain;
import com.iambase.security.LoginGuardService;
import com.iambase.security.TokenService;
import com.iambase.testutil.TestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 会员域认证：注册 / 密码 / 短信 / 微信登录、刷新、登录日志 */
@ExtendWith(MockitoExtension.class)
class MemberAuthServiceTest {

    private static final String PHONE = "13800000000";
    private static final String OPENID = "openid-abc";
    private static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder();
    private static final SlideCaptchaService.Attempt CAPTCHA =
            new SlideCaptchaService.Attempt("captcha-id", 120, 400L);

    @Mock
    private MemberUserMapper memberUserMapper;
    @Mock
    private MemberAuthMapper authMapper;
    @Mock
    private MemberLoginLogMapper loginLogMapper;
    @Mock
    private TokenService tokenService;
    @Mock
    private SmsCodeService smsCodeService;
    @Mock
    private WeChatClient weChatClient;
    @Mock
    private LoginGuardService loginGuard;

    private final IamProperties props = new IamProperties();
    private MemberAuthService service;

    @BeforeEach
    void setUp() {
        service = new MemberAuthService(memberUserMapper, authMapper, loginLogMapper, tokenService,
                smsCodeService, weChatClient, props, loginGuard);
        // 会员落库后由雪花算法回填 id：这里固定成 10，供后续 auth / token 关联
        lenient().doAnswer(invocation -> {
            ((MemberUser) invocation.getArgument(0)).setId(10L);
            return 1;
        }).when(memberUserMapper).insert(any(MemberUser.class));
        lenient().when(tokenService.issueAccessToken(any(), anyLong(), any(), any()))
                .thenAnswer(invocation -> "access:" + invocation.getArgument(1));
        lenient().when(tokenService.issueRefreshToken(any(), anyLong(), any()))
                .thenAnswer(invocation -> "refresh:" + invocation.getArgument(1));
    }

    private static String keyOf(org.junit.jupiter.api.function.Executable call) {
        return assertThrows(BizException.class, call).getMsgKey();
    }

    private static MemberUser member(long id, int status) {
        MemberUser member = new MemberUser();
        member.setId(id);
        member.setNickname("会员");
        member.setStatus(status);
        return member;
    }

    private static MemberAuth auth(long memberId, String type, String identifier, String rawPassword) {
        MemberAuth auth = new MemberAuth();
        auth.setMemberId(memberId);
        auth.setIdentityType(type);
        auth.setIdentifier(identifier);
        auth.setCredential(rawPassword == null ? null : ENCODER.encode(rawPassword));
        return auth;
    }

    private MemberLoginLog insertedLog() {
        ArgumentCaptor<MemberLoginLog> captor = ArgumentCaptor.forClass(MemberLoginLog.class);
        verify(loginLogMapper).insert(captor.capture());
        return captor.getValue();
    }

    /** 断言签发的是会员域 token 对，且 access token 不带 token_version（会员域没有改密踢人） */
    private void assertMemberTokens(MemberAuthService.MemberTokens tokens, long memberId) {
        assertEquals("access:" + memberId, tokens.accessToken());
        assertEquals("refresh:" + memberId, tokens.refreshToken());
        verify(tokenService).issueAccessToken(eq(Domain.MEMBER), eq(memberId), any(), isNull());
    }

    // ────────────────────────── 注册 ──────────────────────────

    @Test
    void registerRequiresAMainlandMobileNumber() {
        for (String phone : List.of("23800000000", "12800000000", "1380000000", "+8613800000000", "")) {
            assertEquals("member.invalidPhone", keyOf(() -> service.register(phone, "123456", "pw123456", null, "", "")), phone);
        }

        verify(smsCodeService, never()).verify(anyString(), anyString());
        verify(memberUserMapper, never()).insert(any(MemberUser.class));
    }

    @Test
    void registerRequiresTheSmsCodeBeforeTouchingTheDatabase() {
        // 注册即建立手机号归属：不验码的话可以用别人的手机号抢先注册
        doThrow(new BizException("验证码错误或已过期", "sms.codeInvalid"))
                .when(smsCodeService).verify(PHONE, "000000");

        assertEquals("sms.codeInvalid", keyOf(
                () -> service.register(PHONE, "000000", "pw123456", null, "", "")));

        verify(authMapper, never()).selectOne(any());
        verify(memberUserMapper, never()).insert(any(MemberUser.class));
    }

    @Test
    void registerCreatesTheMemberTheCredentialAndASession() {
        service.register(PHONE, "123456", "pw123456", "小明", "10.0.0.9", "Mozilla/5.0");

        InOrder order = inOrder(smsCodeService, memberUserMapper, authMapper);
        order.verify(smsCodeService).verify(PHONE, "123456");
        ArgumentCaptor<MemberUser> member = ArgumentCaptor.forClass(MemberUser.class);
        order.verify(memberUserMapper).insert(member.capture());
        ArgumentCaptor<MemberAuth> auth = ArgumentCaptor.forClass(MemberAuth.class);
        order.verify(authMapper).insert(auth.capture());

        assertEquals("小明", member.getValue().getNickname());
        assertEquals(1, member.getValue().getStatus());
        assertEquals(0, member.getValue().getGender());
        assertEquals("", member.getValue().getAvatar());
        assertEquals("10.0.0.9", member.getValue().getRegisteredIp());
        assertTrue(member.getValue().getLastLoginAt() != null, "注册即登录");

        MemberAuth credential = auth.getValue();
        assertEquals(10L, credential.getMemberId());
        assertEquals("phone", credential.getIdentityType());
        assertEquals(PHONE, credential.getIdentifier());
        assertTrue(ENCODER.matches("pw123456", credential.getCredential()));
        assertNotEquals("pw123456", credential.getCredential());

        verify(tokenService).issueRefreshToken(Domain.MEMBER, 10L, "10.0.0.9");
        MemberLoginLog log = insertedLog();
        assertEquals(10L, log.getMemberId());
        assertEquals("phone", log.getIdentityType());
        assertEquals(1, log.getSuccess());
    }

    @Test
    void registerWithoutNicknameGeneratesOne() {
        MemberAuthService.MemberTokens tokens = service.register(PHONE, "123456", "pw123456", "  ", "", "");

        assertTrue(tokens.member().getNickname().matches("用户\\d{4}"), tokens.member().getNickname());
    }

    @Test
    void registerRejectsAnAlreadyRegisteredPhone() {
        when(authMapper.selectOne(any())).thenReturn(auth(10L, "phone", PHONE, "pw123456"));

        assertEquals("member.phoneRegistered", keyOf(
                () -> service.register(PHONE, "123456", "pw123456", null, "", "")));

        verify(memberUserMapper, never()).insert(any(MemberUser.class));
        verify(authMapper, never()).insert(any(MemberAuth.class));
    }

    // ────────────────────────── 密码登录 ──────────────────────────

    @Test
    void passwordLoginSucceedsForPhoneOrEmailIdentities() {
        when(authMapper.selectList(any()))
                .thenReturn(List.of(auth(10L, "email", "m@example.com", "pw123456")));
        when(memberUserMapper.selectById(10L)).thenReturn(member(10L, 1));

        MemberAuthService.MemberTokens tokens = service.loginPassword("m@example.com", "pw123456",
                "10.0.0.9", "ua", CAPTCHA);

        assertMemberTokens(tokens, 10L);
        verify(loginGuard).checkAndVerifyCaptcha("member:m@example.com", CAPTCHA);
        verify(loginGuard).clear("member:m@example.com");
        assertEquals(1, insertedLog().getSuccess());
    }

    @Test
    @SuppressWarnings("unchecked")
    void passwordLoginOnlyConsidersPasswordCapableIdentities() {
        when(authMapper.selectList(any())).thenReturn(List.of());
        when(loginGuard.onPasswordFail(anyString()))
                .thenReturn(new BizException("账号或密码错误…", "login.badCredentials", 1, 6, 24L, 0L));

        assertThrows(BizException.class,
                () -> service.loginPassword(PHONE, "pw123456", "10.0.0.9", "ua", CAPTCHA));

        ArgumentCaptor<Wrapper<MemberAuth>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(authMapper).selectList(captor.capture());
        String sql = TestSupport.sql(captor.getValue());
        assertTrue(sql.contains("identifier =") && sql.contains("identity_type IN"), sql);
        // 微信身份没有口令，不能进入密码比对
        assertTrue(TestSupport.params(captor.getValue()).contains("phone"));
        assertTrue(TestSupport.params(captor.getValue()).contains("email"));
        assertFalse(TestSupport.params(captor.getValue()).contains("wechat"));
    }

    @Test
    void wrongPasswordIsCountedAndLogged() {
        when(authMapper.selectList(any()))
                .thenReturn(List.of(auth(10L, "phone", PHONE, "pw123456")));
        BizException failure = new BizException("账号或密码错误…", "login.badCredentials", 2, 6, 24L, 0L);
        when(loginGuard.onPasswordFail("member:" + PHONE)).thenReturn(failure);

        assertSame(failure, assertThrows(BizException.class,
                () -> service.loginPassword(PHONE, "wrong", "10.0.0.9", "ua", CAPTCHA)));

        MemberLoginLog log = insertedLog();
        assertEquals(0, log.getSuccess());
        assertNull(log.getMemberId());
        assertEquals("password", log.getIdentityType());
        assertEquals(PHONE, log.getIdentifier());
        assertEquals(failure.getMessage(), log.getFailReason());
        verify(loginGuard, never()).clear(anyString());
        verify(tokenService, never()).issueAccessToken(any(), anyLong(), any(), any());
    }

    @Test
    void lockedAccountStopsBeforeTheCredentialLookup() {
        BizException locked = new BizException(423, "已锁定", "login.locked", 6, 24L, 0L);
        doThrow(locked).when(loginGuard).checkAndVerifyCaptcha("member:" + PHONE, CAPTCHA);

        assertSame(locked, assertThrows(BizException.class,
                () -> service.loginPassword(PHONE, "pw123456", "10.0.0.9", "ua", CAPTCHA)));

        verify(authMapper, never()).selectList(any());
        verify(loginGuard, never()).onPasswordFail(anyString());
    }

    @Test
    void disabledMemberGets403Not401() {
        when(authMapper.selectList(any()))
                .thenReturn(List.of(auth(10L, "phone", PHONE, "pw123456")));
        when(memberUserMapper.selectById(10L)).thenReturn(member(10L, 0));

        BizException e = assertThrows(BizException.class,
                () -> service.loginPassword(PHONE, "pw123456", "10.0.0.9", "ua", CAPTCHA));

        assertEquals(403, e.getCode(), "客户端把登录接口的 401 当成「未登录」，禁用要用 403 才弹得出提示");
        assertEquals("auth.disabled", e.getMsgKey());
        assertEquals(0, insertedLog().getSuccess());
        verify(tokenService, never()).issueAccessToken(any(), anyLong(), any(), any());
    }

    @Test
    void memberRowMissingBehindAValidCredentialIsRefused() {
        when(authMapper.selectList(any()))
                .thenReturn(List.of(auth(10L, "phone", PHONE, "pw123456")));
        when(memberUserMapper.selectById(10L)).thenReturn(null);

        BizException e = assertThrows(BizException.class,
                () -> service.loginPassword(PHONE, "pw123456", "10.0.0.9", "ua", CAPTCHA));

        assertEquals(401, e.getCode(), "账号不可用一律 401，与拦截器和其它登录失败一致");
        assertEquals("auth.userMissing", e.getMsgKey());
        verify(tokenService, never()).issueAccessToken(any(), anyLong(), any(), any());
    }

    // ────────────────────────── 短信登录 ──────────────────────────

    @Test
    void smsLoginStopsAtAWrongCode() {
        doThrow(new BizException("验证码错误或已过期", "sms.codeInvalid"))
                .when(smsCodeService).verify(PHONE, "999999");

        assertThrows(BizException.class, () -> service.loginSms(PHONE, "999999", "", ""));

        verify(authMapper, never()).selectOne(any());
    }

    @Test
    void smsLoginNeedsARegisteredPhone() {
        when(authMapper.selectOne(any())).thenReturn(null);

        assertEquals("member.phoneUnregistered", keyOf(() -> service.loginSms(PHONE, "123456", "", "")));

        verify(smsCodeService).verify(PHONE, "123456");
        assertEquals("该手机号未注册", insertedLog().getFailReason());
        verify(tokenService, never()).issueAccessToken(any(), anyLong(), any(), any());
    }

    @Test
    void smsLoginProvesOwnershipAndClearsThePasswordCounter() {
        when(authMapper.selectOne(any())).thenReturn(auth(10L, "phone", PHONE, "pw123456"));
        when(memberUserMapper.selectById(10L)).thenReturn(member(10L, 1));

        MemberAuthService.MemberTokens tokens = service.loginSms(PHONE, "123456", "", "");

        assertMemberTokens(tokens, 10L);
        verify(loginGuard).clear("member:" + PHONE);
        verify(loginGuard, never()).checkAndVerifyCaptcha(anyString(), any());
    }

    // ────────────────────────── 微信登录 ──────────────────────────

    @Test
    void wechatLoginWithABoundIdentityJustLogsIn() {
        when(weChatClient.code2session("wx-code")).thenReturn(new WeChatClient.Session(OPENID, "union-1"));
        when(authMapper.selectOne(any())).thenReturn(auth(10L, "wechat", OPENID, null));
        MemberUser member = member(10L, 1);
        when(memberUserMapper.selectById(10L)).thenReturn(member);

        MemberAuthService.MemberTokens tokens = service.loginWechat("wx-code", "", "");

        assertMemberTokens(tokens, 10L);
        assertTrue(member.getLastLoginAt() != null);
        verify(memberUserMapper).updateById(member);
        verify(authMapper, never()).insert(any(MemberAuth.class));
    }

    @Test
    void firstWechatLoginRegistersAMemberWhenAutoRegisterIsOn() {
        when(weChatClient.code2session("wx-code")).thenReturn(new WeChatClient.Session(OPENID, null));
        when(authMapper.selectOne(any())).thenReturn(null);

        MemberAuthService.MemberTokens tokens = service.loginWechat("wx-code", "10.0.0.9", "ua");

        assertEquals(10L, tokens.member().getId());
        assertTrue(tokens.member().getNickname().matches("微信用户\\d{4}"), tokens.member().getNickname());
        ArgumentCaptor<MemberAuth> auth = ArgumentCaptor.forClass(MemberAuth.class);
        verify(authMapper).insert(auth.capture());
        assertEquals("wechat", auth.getValue().getIdentityType());
        assertEquals(OPENID, auth.getValue().getIdentifier());
        assertNull(auth.getValue().getCredential(), "微信身份没有口令");
        assertEquals(1, insertedLog().getSuccess());
    }

    @Test
    void wechatLoginWithoutAutoRegisterRefusesUnboundIdentities() {
        props.getWechat().setAutoRegister(false);
        when(weChatClient.code2session("wx-code")).thenReturn(new WeChatClient.Session(OPENID, null));
        when(authMapper.selectOne(any())).thenReturn(null);

        assertEquals("member.wechatUnbound", keyOf(() -> service.loginWechat("wx-code", "", "")));

        verify(memberUserMapper, never()).insert(any(MemberUser.class));
        verify(authMapper, never()).insert(any(MemberAuth.class));
    }

    @Test
    void wechatGatewayFailurePropagatesWithoutSideEffects() {
        BizException notConfigured = new BizException("未配置微信登录", "wechat.notConfigured");
        when(weChatClient.code2session("wx-code")).thenThrow(notConfigured);

        assertSame(notConfigured, assertThrows(BizException.class, () -> service.loginWechat("wx-code", "", "")));

        verify(authMapper, never()).selectOne(any());
        verify(memberUserMapper, never()).insert(any(MemberUser.class));
    }

    @Test
    void disabledMemberCannotEnterThroughWechat() {
        when(weChatClient.code2session("wx-code")).thenReturn(new WeChatClient.Session(OPENID, null));
        when(authMapper.selectOne(any())).thenReturn(auth(10L, "wechat", OPENID, null));
        when(memberUserMapper.selectById(10L)).thenReturn(member(10L, 0));

        assertEquals(403, assertThrows(BizException.class,
                () -> service.loginWechat("wx-code", "", "")).getCode());
    }

    // ────────────────────────── 刷新 / 登出 ──────────────────────────

    @Test
    void refreshRotatesIntoANewTokenPair() {
        when(tokenService.consumeRefreshToken("raw", Domain.MEMBER)).thenReturn(10L);
        MemberUser member = member(10L, 1);
        when(memberUserMapper.selectById(10L)).thenReturn(member);

        MemberAuthService.MemberTokens tokens = service.refresh("raw");

        assertSame(member, tokens.member());
        assertMemberTokens(tokens, 10L);
        verify(tokenService).issueRefreshToken(Domain.MEMBER, 10L, "");
    }

    @Test
    void refreshIsRefusedForDisabledOrMissingMembers() {
        when(tokenService.consumeRefreshToken("raw", Domain.MEMBER)).thenReturn(10L, 10L);
        when(memberUserMapper.selectById(10L)).thenReturn(member(10L, 0), null);

        for (int i = 0; i < 2; i++) {
            BizException e = assertThrows(BizException.class, () -> service.refresh("raw"));
            assertEquals(401, e.getCode());
            assertEquals("auth.memberUnavailable", e.getMsgKey());
        }

        verify(tokenService, never()).issueAccessToken(any(), anyLong(), any(), any());
    }

    @Test
    void anInvalidRefreshTokenPropagatesFromTheTokenService() {
        BizException invalid = new BizException(401, "refresh token 无效", "refresh.invalid");
        when(tokenService.consumeRefreshToken("raw", Domain.MEMBER)).thenThrow(invalid);

        assertSame(invalid, assertThrows(BizException.class, () -> service.refresh("raw")));

        verify(memberUserMapper, never()).selectById(any());
    }

    @Test
    void logoutRevokesOnlyThePresentedToken() {
        service.logout("raw");

        verify(tokenService).revokeRefreshToken("raw");
        verify(tokenService, never()).revokeAllRefreshTokens(any(), anyLong());
    }

    // ────────────────────────── 查询 / 登录日志 ──────────────────────────

    @Test
    void requireMemberAndAuthsNeedAnExistingMember() {
        when(memberUserMapper.selectById(9L)).thenReturn(null);

        assertEquals("member.notFound", keyOf(() -> service.requireMember(9L)));

        when(authMapper.selectList(any())).thenReturn(List.of());
        assertEquals(List.of(), service.authsOf(9L));
    }

    @Test
    void loginLogFieldsAreTruncatedAndWriteFailuresAreSwallowed() {
        when(authMapper.selectList(any())).thenReturn(List.of());
        when(loginGuard.onPasswordFail(anyString()))
                .thenReturn(new BizException("r".repeat(300), "login.badCredentials", 1, 6, 24L, 0L));

        assertThrows(BizException.class,
                () -> service.loginPassword("i".repeat(200), "wrong", "10.0.0.9", "u".repeat(600), CAPTCHA));

        MemberLoginLog log = insertedLog();
        assertEquals(128, log.getIdentifier().length());
        assertEquals(255, log.getUserAgent().length());
        assertEquals(128, log.getFailReason().length());
        assertEquals("10.0.0.9", log.getIp());
    }

    @Test
    @SuppressWarnings("unchecked")
    void loginStillWorksWhenTheLogWriteFails() {
        when(authMapper.selectList(any()))
                .thenReturn(List.of(auth(10L, "phone", PHONE, "pw123456")));
        when(memberUserMapper.selectById(10L)).thenReturn(member(10L, 1));
        when(loginLogMapper.insert(any(MemberLoginLog.class))).thenThrow(new RuntimeException("db down"));

        assertEquals("access:10", service.loginPassword(PHONE, "pw123456", "", "", CAPTCHA).accessToken());
    }

    // ────────────────────────── 登录日志 vs 来源限流 ──────────────────────────

    @Test
    void aRequestRejectedByTheSourceLimitLeavesNoLoginLogRow() {
        BizException throttled = new BizException(ApiCodes.IP_THROTTLED, "登录尝试过于频繁，请稍后再试", "login.ipThrottled");
        doThrow(throttled).when(loginGuard).checkAndVerifyCaptcha("member:" + PHONE, CAPTCHA);

        assertSame(throttled, assertThrows(BizException.class,
                () -> service.loginPassword(PHONE, "pw123456", "203.0.113.9", "ua", CAPTCHA)));

        verify(loginLogMapper, never()).insert(any(MemberLoginLog.class));
    }

    @Test
    void aLockedOrCaptchaBlockedAttemptIsWrittenToTheLoginLogLikeTheAdminDomain() {
        // 管理域一直在记这一段；会员域补齐：被拦在验证码 / 锁定阶段的尝试也是失败登录
        BizException locked = new BizException(423, "已锁定", "login.locked", 6, 2L, 0L);
        doThrow(locked).when(loginGuard).checkAndVerifyCaptcha("member:" + PHONE, CAPTCHA);

        assertThrows(BizException.class, () -> service.loginPassword(PHONE, "pw123456", "10.0.0.9", "ua", CAPTCHA));

        MemberLoginLog log = insertedLog();
        assertEquals(0, log.getSuccess());
        assertEquals("已锁定", log.getFailReason());
        assertEquals(PHONE, log.getIdentifier());
    }
}
