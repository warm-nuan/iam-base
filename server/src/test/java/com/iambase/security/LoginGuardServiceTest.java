package com.iambase.security;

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

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LoginGuardServiceTest {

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
}
