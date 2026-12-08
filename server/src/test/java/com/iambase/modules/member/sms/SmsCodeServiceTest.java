package com.iambase.modules.member.sms;

import com.iambase.common.SlidingWindows;
import java.util.concurrent.atomic.AtomicLong;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.doThrow;
import com.iambase.common.BizException;
import com.iambase.config.IamProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** 短信验证码：6 位随机、只存内存、60 秒发送间隔、校验即销毁 */
@ExtendWith(MockitoExtension.class)
class SmsCodeServiceTest {

    private static final String PHONE = "13800000000";

    @Mock
    private SmsProvider smsProvider;

    private final IamProperties props = new IamProperties();
    private SmsCodeService service;

    @BeforeEach
    void setUp() {
        service = new SmsCodeService(smsProvider, props);
    }

    /** 带可控时钟的服务：重发间隔与日上限都按这个时钟算，测试不必真的等待 */
    private SmsCodeService[] withClock(AtomicLong millis) {
        SmsCodeService clocked = new SmsCodeService(smsProvider, props, new SlidingWindows(millis::get));
        return new SmsCodeService[]{clocked};
    }

    private static void aMinuteLater(AtomicLong millis) {
        millis.addAndGet(61_000L);
    }

    private String sentCode() {
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(smsProvider).send(eq(PHONE), code.capture());
        return code.getValue();
    }

    @Test
    void sendHandsASixDigitCodeToTheProviderAndReturnsNothingByDefault() {
        assertNull(service.send(PHONE), "生产配置下验证码不得回显");

        assertTrue(sentCode().matches("\\d{6}"));
    }

    @Test
    void echoCodeModeReturnsTheSameCodeThatWasSent() {
        props.getSms().setEchoCode(true); // 仅限本地联调

        String echoed = service.send(PHONE);

        assertEquals(sentCode(), echoed);
    }

    @Test
    void resendWithinSixtySecondsIsThrottled() {
        service.send(PHONE);

        BizException e = assertThrows(BizException.class, () -> service.send(PHONE));

        assertEquals(429, e.getCode());
        assertEquals("sms.throttled", e.getMsgKey());
        verify(smsProvider, times(1)).send(anyString(), anyString()); // 被限流的那次不再触发短信
    }

    @Test
    void throttleIsPerPhone() {
        service.send(PHONE);
        service.send("13900000000");

        verify(smsProvider, times(2)).send(anyString(), anyString());
    }

    @Test
    void verifyAcceptsTheCodeAndBurnsIt() {
        props.getSms().setEchoCode(true);
        String code = service.send(PHONE);

        service.verify(PHONE, code);

        BizException reuse = assertThrows(BizException.class, () -> service.verify(PHONE, code));
        assertEquals("sms.codeInvalid", reuse.getMsgKey());
    }

    @Test
    void aWrongAttemptBurnsTheCodeToo() {
        // 猜错一次即作废：不能对着同一个验证码反复枚举
        props.getSms().setEchoCode(true);
        String code = service.send(PHONE);

        assertThrows(BizException.class, () -> service.verify(PHONE, "000000".equals(code) ? "111111" : "000000"));

        BizException then = assertThrows(BizException.class, () -> service.verify(PHONE, code));
        assertEquals("sms.codeInvalid", then.getMsgKey());
    }

    @Test
    void codesAreBoundToTheirPhone() {
        props.getSms().setEchoCode(true);
        String code = service.send(PHONE);

        // 同一个验证码拿到别的手机号上用：无效，且不消耗原手机号的验证码
        assertThrows(BizException.class, () -> service.verify("13900000000", code));
        service.verify(PHONE, code);
    }

    @Test
    void aPhoneThatNeverRequestedACodeIsRejected() {
        assertThrows(BizException.class, () -> service.verify(PHONE, "123456"));
    }

    @Test
    void aBlankAttemptStillBurnsTheEntry() {
        // verify 一进来就从存储里移除：空验证码的尝试同样会让这条作废
        props.getSms().setEchoCode(true);
        String code = service.send(PHONE);

        assertThrows(BizException.class, () -> service.verify(PHONE, null));
        assertThrows(BizException.class, () -> service.verify(PHONE, code));
    }

    // ────────────────────────── 手机号日上限 ──────────────────────────

    @Test
    void aPhoneGetsAtMostSixCodesADay() {
        AtomicLong millis = new AtomicLong(1_000_000L);
        SmsCodeService clocked = withClock(millis)[0];

        for (int i = 0; i < 6; i++) {
            clocked.send(PHONE);
            aMinuteLater(millis); // 每次都隔开重发间隔，只考日上限
        }
        BizException seventh = assertThrows(BizException.class, () -> clocked.send(PHONE));

        assertEquals(429, seventh.getCode());
        assertEquals("sms.dailyLimit", seventh.getMsgKey());
        verify(smsProvider, times(6)).send(anyString(), anyString()); // 第 7 条没有发出去
    }

    @Test
    void dailyLimitIsPerPhoneAndCountsOnlyThatPhone() {
        AtomicLong millis = new AtomicLong(1_000_000L);
        SmsCodeService clocked = withClock(millis)[0];
        for (int i = 0; i < 6; i++) {
            clocked.send(PHONE);
            aMinuteLater(millis);
        }
        assertThrows(BizException.class, () -> clocked.send(PHONE));

        clocked.send("13900000000"); // 别的号码不受影响

        verify(smsProvider, times(7)).send(anyString(), anyString());
    }

    @Test
    void theDailyAllowanceComesBackAfterADay() {
        AtomicLong millis = new AtomicLong(1_000_000L);
        SmsCodeService clocked = withClock(millis)[0];
        for (int i = 0; i < 6; i++) {
            clocked.send(PHONE);
            aMinuteLater(millis);
        }
        assertThrows(BizException.class, () -> clocked.send(PHONE));

        millis.addAndGet(24L * 60 * 60 * 1000);

        clocked.send(PHONE);
        verify(smsProvider, times(7)).send(anyString(), anyString());
    }

    @Test
    void aFailedSendDoesNotCostThePhoneAnything() {
        // 通道抛异常：验证码不落存、不占重发间隔、不占日额度——否则通道一抖动机主就白白少一条
        AtomicLong millis = new AtomicLong(1_000_000L);
        SmsCodeService clocked = withClock(millis)[0];
        doThrow(new IllegalStateException("gateway down")).doNothing().when(smsProvider).send(anyString(), anyString());

        assertThrows(IllegalStateException.class, () -> clocked.send(PHONE));
        clocked.send(PHONE); // 立刻重发是允许的

        verify(smsProvider, times(2)).send(anyString(), anyString());
    }

    @Test
    void dailyLimitCanBeTurnedOff() {
        AtomicLong millis = new AtomicLong(1_000_000L);
        props.getSms().setDailyLimit(0);
        SmsCodeService clocked = withClock(millis)[0];

        for (int i = 0; i < 20; i++) {
            clocked.send(PHONE);
            aMinuteLater(millis);
        }

        verify(smsProvider, times(20)).send(anyString(), anyString());
    }

    @Test
    void resendIntervalFollowsTheSameClock() {
        AtomicLong millis = new AtomicLong(1_000_000L);
        SmsCodeService clocked = withClock(millis)[0];
        clocked.send(PHONE);
        millis.addAndGet(59_000L);
        assertEquals("sms.throttled", assertThrows(BizException.class, () -> clocked.send(PHONE)).getMsgKey());
        millis.addAndGet(2_000L);
        clocked.send(PHONE);

        verify(smsProvider, times(2)).send(anyString(), anyString());
    }
}
