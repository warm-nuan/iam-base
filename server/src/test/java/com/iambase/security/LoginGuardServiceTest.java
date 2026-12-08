package com.iambase.security;

import com.iambase.common.SlidingWindows;
import org.junit.jupiter.api.AfterEach;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import java.util.concurrent.atomic.AtomicLong;
import static org.mockito.Mockito.times;
import com.iambase.common.ApiCodes;
import com.iambase.common.BizException;
import com.iambase.config.IamProperties;
import com.iambase.modules.captcha.SlideCaptchaService;
import com.iambase.modules.system.entity.SysLoginGuard;
import com.iambase.modules.system.mapper.SysLoginGuardMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LoginGuardServiceTest {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    @Mock
    private SysLoginGuardMapper guardMapper;

    private final IamProperties props = new IamProperties();
    private LoginGuardService guard;

    @BeforeEach
    void setUp() {
        guard = new LoginGuardService(guardMapper, props, new SlideCaptchaService());
    }

    private SysLoginGuard row(int failCount, LocalDateTime lockedUntil) {
        SysLoginGuard g = new SysLoginGuard();
        g.setGuardKey("admin:admin");
        g.setFailCount(failCount);
        g.setLockedUntil(lockedUntil);
        return g;
    }

    @Test
    void lockedAccountRejectedWith423AndRemainingTime() {
        when(guardMapper.selectById("admin:admin"))
                .thenReturn(row(6, LocalDateTime.now().plusHours(23).plusMinutes(30)));
        BizException e = assertThrows(BizException.class, () -> guard.check("admin:admin"));
        assertEquals(ApiCodes.ACCOUNT_LOCKED, e.getCode());
        assert e.getMessage().contains("小时");
        assert e.getMessage().contains("自动解锁");
    }

    @Test
    void expiredLockAutoCleared() {
        when(guardMapper.selectById("admin:admin"))
                .thenReturn(row(6, LocalDateTime.now().minusSeconds(5)));
        assertEquals(0, guard.check("admin:admin"));
        verify(guardMapper).deleteById("admin:admin");
    }

    @Test
    void captchaRequiredAfterFirstFailure() {
        when(guardMapper.selectById("admin:admin")).thenReturn(row(1, null));
        // 已失败 1 次：不提交滑块 → 4001
        BizException e = assertThrows(BizException.class,
                () -> guard.checkAndVerifyCaptcha("admin:admin", null));
        assertEquals(ApiCodes.CAPTCHA_REQUIRED, e.getCode());
    }

    @Test
    void noCaptchaNeededOnCleanAccount() {
        when(guardMapper.selectById("admin:admin")).thenReturn(null);
        guard.checkAndVerifyCaptcha("admin:admin", null); // 不抛异常
        verify(guardMapper, never()).deleteById(anyString());
    }

    @Test
    void passwordFailLocksAtThreshold() {
        when(guardMapper.selectById("admin:admin")).thenReturn(row(6, null));
        BizException e = assertThrows(BizException.class,
                () -> { throw guard.onPasswordFail("admin:admin"); });
        assertEquals(ApiCodes.ACCOUNT_LOCKED, e.getCode());
        verify(guardMapper).lock(eq("admin:admin"), any(LocalDateTime.class));
    }

    @Test
    void passwordFailBelowThresholdCountsDown() {
        when(guardMapper.selectById("admin:admin")).thenReturn(row(2, null));
        BizException e = guard.onPasswordFail("admin:admin");
        assertEquals(400, e.getCode());
        assert e.getMessage().contains("2/6");
        verify(guardMapper, never()).lock(anyString(), any());
    }

    // ────────────────────────── 可配置阈值 ──────────────────────────

    @Test
    void captchaNotRequiredBelowConfiguredThreshold() {
        props.getLogin().setCaptchaAfterFailures(3);
        when(guardMapper.selectById("admin:admin")).thenReturn(row(2, null));
        guard.checkAndVerifyCaptcha("admin:admin", null); // 已失败 2 次 < 3：不抛异常
    }

    @Test
    void captchaRequiredAtConfiguredThresholdAndVerified() {
        props.getLogin().setCaptchaAfterFailures(3);
        SlideCaptchaService captcha = mock(SlideCaptchaService.class);
        guard = new LoginGuardService(guardMapper, props, captcha);
        when(guardMapper.selectById("admin:admin")).thenReturn(row(3, null));
        SlideCaptchaService.Attempt attempt = new SlideCaptchaService.Attempt("id", 120, 400L);

        guard.checkAndVerifyCaptcha("admin:admin", attempt);

        verify(captcha).verify(attempt);
    }

    @Test
    void zeroThresholdRequiresCaptchaOnEveryLogin() {
        // 0 = 每次登录都要滑块，哪怕从未失败过
        props.getLogin().setCaptchaAfterFailures(0);
        SlideCaptchaService captcha = mock(SlideCaptchaService.class);
        guard = new LoginGuardService(guardMapper, props, captcha);
        when(guardMapper.selectById("admin:admin")).thenReturn(null);

        guard.checkAndVerifyCaptcha("admin:admin", null);

        verify(captcha).verify(null);
    }

    @Test
    void failedCaptchaStopsTheLoginBeforeAnyPasswordCheck() {
        SlideCaptchaService captcha = mock(SlideCaptchaService.class);
        doThrow(new BizException(ApiCodes.CAPTCHA_INVALID, "滑块验证未通过，请重新拖动", "captcha.invalid"))
                .when(captcha).verify(any());
        guard = new LoginGuardService(guardMapper, props, captcha);
        when(guardMapper.selectById("admin:admin")).thenReturn(row(1, null));

        BizException e = assertThrows(BizException.class, () -> guard.checkAndVerifyCaptcha(
                "admin:admin", new SlideCaptchaService.Attempt("id", 1, 100L)));

        assertEquals(ApiCodes.CAPTCHA_INVALID, e.getCode());
        verify(guardMapper, never()).incrementFail(anyString()); // 滑块没过不消耗密码失败次数
    }

    @Test
    void lockedAccountIsReportedBeforeCaptchaIsAsked() {
        // 已锁定：直接 423，不再要求滑块（否则前端会先弹验证码再报锁定）
        SlideCaptchaService captcha = mock(SlideCaptchaService.class);
        guard = new LoginGuardService(guardMapper, props, captcha);
        when(guardMapper.selectById("admin:admin"))
                .thenReturn(row(6, LocalDateTime.now().plusHours(20)));

        BizException e = assertThrows(BizException.class,
                () -> guard.checkAndVerifyCaptcha("admin:admin", null));

        assertEquals(ApiCodes.ACCOUNT_LOCKED, e.getCode());
        verify(captcha, never()).verify(any());
    }

    // ────────────────────────── 可配置上限与锁定时长 ──────────────────────────

    @Test
    void lockKicksInAtConfiguredThresholdWithMinuteDuration() {
        props.getLogin().setMaxFailAttempts(3);
        props.getLogin().setLockDuration(Duration.ofMinutes(30));
        when(guardMapper.selectById("admin:admin")).thenReturn(row(3, null));

        BizException e = guard.onPasswordFail("admin:admin");

        assertEquals(ApiCodes.ACCOUNT_LOCKED, e.getCode());
        assertEquals("login.locked", e.getMsgKey());
        // 词条参数：{次数, 小时数, 分钟数}，时长二者恰一个非零
        assertArrayEquals(new Object[]{3, 0L, 30L}, e.getArgs());
        assertTrue(e.getMessage().contains("30 分钟"), e.getMessage());
        assertFalse(e.getMessage().contains("24"), e.getMessage());
        verify(guardMapper).lock(eq("admin:admin"), any(LocalDateTime.class));
    }

    @Test
    void belowConfiguredThresholdCountsAgainstIt() {
        props.getLogin().setMaxFailAttempts(3);
        when(guardMapper.selectById("admin:admin")).thenReturn(row(2, null));

        BizException e = guard.onPasswordFail("admin:admin");

        assertEquals(400, e.getCode());
        assertEquals("login.badCredentials", e.getMsgKey());
        // 默认锁定时长 2 小时：词条参数 {已失败次数, 上限, 小时数, 分钟数}
        assertArrayEquals(new Object[]{2, 3, 2L, 0L}, e.getArgs());
        assertTrue(e.getMessage().contains("2/3"), e.getMessage());
        verify(guardMapper, never()).lock(anyString(), any());
    }

    // ────────────────────────── 锁定提示 ──────────────────────────

    @Test
    void remainingUnderOneHourReportsMinutesOnly() {
        // 剩余分钟数向上取整：还剩 29 分 40 秒显示 30 分钟，避免出现「剩余 0 分钟」
        LocalDateTime until = LocalDateTime.now().plusMinutes(29).plusSeconds(40);
        when(guardMapper.selectById("admin:admin")).thenReturn(row(6, until));

        BizException e = assertThrows(BizException.class, () -> guard.check("admin:admin"));

        assertEquals("login.lockedRemaining", e.getMsgKey());
        assertTrue(e.getMessage().contains("剩余 30 分钟"), e.getMessage());
        assertFalse(e.getMessage().contains("小时"), e.getMessage());
        // {剩余小时, 剩余分钟, 解锁时刻, 是否明日}
        assertArrayEquals(new Object[]{0L, 30L, until.format(TIME), tomorrowFlag(until)}, e.getArgs());
    }

    @Test
    void remainingOverOneHourReportsHoursAndMinutes() {
        LocalDateTime until = LocalDateTime.now().plusHours(2).plusMinutes(15).plusSeconds(10);
        when(guardMapper.selectById("admin:admin")).thenReturn(row(6, until));

        BizException e = assertThrows(BizException.class, () -> guard.check("admin:admin"));

        assertTrue(e.getMessage().contains("剩余 2 小时 15 分钟"), e.getMessage());
        assertArrayEquals(new Object[]{2L, 15L, until.format(TIME), tomorrowFlag(until)}, e.getArgs());
    }

    @Test
    void lockCrossingMidnightIsFlaggedForTheTomorrowWording() {
        // 解锁时刻落在明天：词条参数置 1，文案带「明日」
        LocalDateTime until = LocalDate.now().plusDays(1).atTime(9, 30);
        when(guardMapper.selectById("admin:admin")).thenReturn(row(6, until));

        BizException e = assertThrows(BizException.class, () -> guard.check("admin:admin"));

        assertEquals(1, e.getArgs()[3]);
        assertTrue(e.getMessage().contains("明日 09:30"), e.getMessage());
    }

    private static int tomorrowFlag(LocalDateTime until) {
        return until.toLocalDate().isAfter(LocalDate.now()) ? 1 : 0;
    }

    // ────────────────────────── 其它 ──────────────────────────

    @Test
    void nullFailCountIsTreatedAsZero() {
        SysLoginGuard g = row(0, null);
        g.setFailCount(null);
        when(guardMapper.selectById("admin:admin")).thenReturn(g);

        assertEquals(0, guard.check("admin:admin"));
        verify(guardMapper, never()).deleteById(anyString());
    }

    @Test
    void clearRemovesTheCounter() {
        guard.clear("admin:admin");
        verify(guardMapper).deleteById("admin:admin");
    }

    @Test
    void guardKeysAreNamespacedPerDomain() {
        // 两域共用一张 sys_login_guard 表：同名标识（如用户名恰好是手机号）不能互相干扰
        assertEquals("admin:ops", LoginGuardService.adminKey("ops"));
        assertEquals("member:13800000000", LoginGuardService.memberKey("13800000000"));
    }

    // ────────────────────────── 来源 IP 维度 ──────────────────────────

    private final AtomicLong millis = new AtomicLong(1_000_000L);

    /** 带可控时钟的服务：来源计数按这个时钟推进 */
    private LoginGuardService clocked(SysLoginGuardMapper mapper) {
        return new LoginGuardService(mapper, props, new SlideCaptchaService(), new SlidingWindows(millis::get));
    }

    /** 绑定一个请求上下文：ClientIps.current() 从这里取来源地址 */
    private static void fromSource(String ip) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/admin/auth/login");
        request.setRemoteAddr(ip);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @AfterEach
    void detachSource() {
        RequestContextHolder.resetRequestAttributes();
    }

    /** 这个账号已经失败过 → 每次登录都要验证码 → 不带验证码的请求必然失败 */
    private void accountAlreadyFailed(LoginGuardService service) {
        when(guardMapper.selectById("admin:nobody")).thenReturn(row(2, null));
    }

    @Test
    void sourceThatFailsTooOftenIsCutOffBeforeTheAccountIsLookedAt() {
        props.getLogin().setIpMaxFailures(3);
        LoginGuardService service = clocked(guardMapper);
        fromSource("203.0.113.9");
        accountAlreadyFailed(service);

        for (int i = 0; i < 3; i++) {
            assertEquals(ApiCodes.CAPTCHA_REQUIRED, assertThrows(BizException.class,
                    () -> service.checkAndVerifyCaptcha("admin:nobody", null)).getCode());
        }

        // 第 4 次：来源被限制。既不查账号，也不要求验证码
        BizException e = assertThrows(BizException.class, () -> service.checkAndVerifyCaptcha("admin:nobody", null));
        assertEquals(ApiCodes.IP_THROTTLED, e.getCode());
        assertEquals("login.ipThrottled", e.getMsgKey());
        assertTrue(LoginGuardService.isSourceThrottled(e));
        verify(guardMapper, times(3)).selectById("admin:nobody");
    }

    @Test
    void cutOffAppliesPerSource() {
        props.getLogin().setIpMaxFailures(2);
        LoginGuardService service = clocked(guardMapper);
        fromSource("203.0.113.9");
        accountAlreadyFailed(service);
        for (int i = 0; i < 2; i++) {
            assertThrows(BizException.class, () -> service.checkAndVerifyCaptcha("admin:nobody", null));
        }

        fromSource("198.51.100.4"); // 另一个来源不受影响

        assertEquals(ApiCodes.CAPTCHA_REQUIRED, assertThrows(BizException.class,
                () -> service.checkAndVerifyCaptcha("admin:nobody", null)).getCode());
        verify(guardMapper, times(3)).selectById("admin:nobody");
    }

    @Test
    void sourceRecoversOnceTheWindowHasPassed() {
        props.getLogin().setIpMaxFailures(2);
        LoginGuardService service = clocked(guardMapper);
        fromSource("203.0.113.9");
        accountAlreadyFailed(service);
        for (int i = 0; i < 2; i++) {
            assertThrows(BizException.class, () -> service.checkAndVerifyCaptcha("admin:nobody", null));
        }
        assertEquals(ApiCodes.IP_THROTTLED, assertThrows(BizException.class,
                () -> service.checkAndVerifyCaptcha("admin:nobody", null)).getCode());

        millis.addAndGet(props.getLogin().getIpFailWindow().toMillis() + 1); // 窗口滑过

        assertEquals(ApiCodes.CAPTCHA_REQUIRED, assertThrows(BizException.class,
                () -> service.checkAndVerifyCaptcha("admin:nobody", null)).getCode());
    }

    @Test
    void rejectedRequestsDoNotExtendTheThrottle() {
        props.getLogin().setIpMaxFailures(2);
        LoginGuardService service = clocked(guardMapper);
        fromSource("203.0.113.9");
        accountAlreadyFailed(service);
        long lastCountedFailure = 0;
        for (int i = 0; i < 2; i++) {
            assertThrows(BizException.class, () -> service.checkAndVerifyCaptcha("admin:nobody", null));
            lastCountedFailure = millis.get();
        }
        millis.set(lastCountedFailure + 1_000);
        for (int i = 0; i < 20; i++) { // 继续撞：这些请求不再计数
            assertEquals(ApiCodes.IP_THROTTLED, assertThrows(BizException.class,
                    () -> service.checkAndVerifyCaptcha("admin:nobody", null)).getCode());
        }

        // 恢复时间从「最后一次被计数的失败」算起，而不是从最后一次被拒绝的请求算起：
        // 否则只要一直撞就一直出不来
        millis.set(lastCountedFailure + props.getLogin().getIpFailWindow().toMillis() + 1);
        assertEquals(ApiCodes.CAPTCHA_REQUIRED, assertThrows(BizException.class,
                () -> service.checkAndVerifyCaptcha("admin:nobody", null)).getCode());
    }

    @Test
    void passwordFailuresCountAgainstTheSourceToo() {
        props.getLogin().setIpMaxFailures(2);
        LoginGuardService service = clocked(guardMapper);
        fromSource("203.0.113.9");
        when(guardMapper.selectById("admin:nobody")).thenReturn(row(1, null));

        for (int i = 0; i < 2; i++) {
            assertEquals(400, service.onPasswordFail("admin:nobody").getCode());
        }

        assertEquals(ApiCodes.IP_THROTTLED, assertThrows(BizException.class,
                () -> service.checkAndVerifyCaptcha("admin:admin", null)).getCode()); // 换账号名也没用
    }

    @Test
    void withoutARequestContextNothingIsLimited() {
        props.getLogin().setIpMaxFailures(1);
        LoginGuardService service = clocked(guardMapper);
        accountAlreadyFailed(service); // 没有来源地址可归因（定时任务 / 单测）：不限制

        for (int i = 0; i < 5; i++) {
            assertEquals(ApiCodes.CAPTCHA_REQUIRED, assertThrows(BizException.class,
                    () -> service.checkAndVerifyCaptcha("admin:nobody", null)).getCode());
        }
        assertEquals(400, service.onPasswordFail("admin:nobody").getCode());
    }

    @Test
    void sourceLimitCanBeDisabled() {
        props.getLogin().setIpMaxFailures(0);
        LoginGuardService service = clocked(guardMapper);
        fromSource("203.0.113.9");
        accountAlreadyFailed(service);

        for (int i = 0; i < 50; i++) {
            assertEquals(ApiCodes.CAPTCHA_REQUIRED, assertThrows(BizException.class,
                    () -> service.checkAndVerifyCaptcha("admin:nobody", null)).getCode());
        }
    }

    @Test
    void otherRateLimitsAreNotMistakenForSourceThrottling() {
        // 同样是 429，短信重发限流不是「来源被限制」——调用方据此决定要不要写登录日志
        assertFalse(LoginGuardService.isSourceThrottled(new BizException(429, "发送过于频繁", "sms.throttled")));
        assertTrue(LoginGuardService.isSourceThrottled(
                new BizException(ApiCodes.IP_THROTTLED, "x", "login.ipThrottled")));
    }
}
