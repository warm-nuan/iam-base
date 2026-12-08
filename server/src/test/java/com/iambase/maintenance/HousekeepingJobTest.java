package com.iambase.maintenance;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.iambase.config.IamProperties;
import com.iambase.modules.member.entity.MemberLoginLog;
import com.iambase.modules.member.mapper.MemberLoginLogMapper;
import com.iambase.modules.system.entity.SysAuditLog;
import com.iambase.modules.system.entity.SysLoginGuard;
import com.iambase.modules.system.entity.SysLoginLog;
import com.iambase.modules.system.mapper.SysAuditLogMapper;
import com.iambase.modules.system.mapper.SysLoginGuardMapper;
import com.iambase.modules.system.mapper.SysLoginLogMapper;
import com.iambase.security.TokenService;
import com.iambase.testutil.TestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 每日维护：只删过期的行、保留期为 0 的项不碰、一步失败不拖累其余 */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unchecked")
class HousekeepingJobTest {

    @Mock private TokenService tokenService;
    @Mock private SysLoginGuardMapper guardMapper;
    @Mock private SysLoginLogMapper loginLogMapper;
    @Mock private MemberLoginLogMapper memberLoginLogMapper;
    @Mock private SysAuditLogMapper auditLogMapper;

    private final IamProperties props = new IamProperties();
    private HousekeepingJob job;

    @BeforeEach
    void setUp() {
        TestSupport.initEntityMetadata();
        job = new HousekeepingJob(tokenService, guardMapper, loginLogMapper, memberLoginLogMapper, auditLogMapper, props);
    }

    private static <W extends Wrapper<?>> ArgumentCaptor<W> wrapperCaptor() {
        return ArgumentCaptor.forClass((Class<W>) (Class<?>) Wrapper.class);
    }

    /** 条件里最早的那个时间点应落在「now 减去保留期」附近（条件参数是无序的，不能按位置取） */
    private static void assertCutoff(Object wrapper, int days) {
        List<LocalDateTime> times = TestSupport.params(wrapper).stream()
                .filter(LocalDateTime.class::isInstance).map(LocalDateTime.class::cast).toList();
        assertTrue(!times.isEmpty(), "条件里没有时间参数: " + TestSupport.sql(wrapper));
        LocalDateTime cutoff = Collections.min(times);
        LocalDateTime expected = LocalDateTime.now().minusDays(days);
        assertTrue(!cutoff.isBefore(expected.minusMinutes(5)) && !cutoff.isAfter(expected.plusMinutes(1)),
                "cutoff " + cutoff + " 不是 now - " + days + " 天");
    }

    @Test
    void runPurgesEveryTableByItsOwnRetention() {
        job.run();

        verify(tokenService).purgeExpiredRefreshTokens();

        ArgumentCaptor<Wrapper<SysLoginGuard>> guard = wrapperCaptor();
        verify(guardMapper).delete(guard.capture());
        String guardSql = TestSupport.sql(guard.getValue());
        // 只动「未锁定，或锁定已过期」的旧行：仍处于锁定中的行不能被放出来
        assertTrue(guardSql.contains("updated_at") && guardSql.contains("locked_until"), guardSql);
        assertCutoff(guard.getValue(), 30);

        ArgumentCaptor<Wrapper<SysLoginLog>> adminLog = wrapperCaptor();
        verify(loginLogMapper).delete(adminLog.capture());
        assertTrue(TestSupport.sql(adminLog.getValue()).contains("created_at"));
        assertCutoff(adminLog.getValue(), 180);

        ArgumentCaptor<Wrapper<MemberLoginLog>> memberLog = wrapperCaptor();
        verify(memberLoginLogMapper).delete(memberLog.capture());
        assertTrue(TestSupport.sql(memberLog.getValue()).contains("created_at"));
        assertCutoff(memberLog.getValue(), 180);

        ArgumentCaptor<Wrapper<SysAuditLog>> audit = wrapperCaptor();
        verify(auditLogMapper).delete(audit.capture());
        assertTrue(TestSupport.sql(audit.getValue()).contains("created_at"));
        assertCutoff(audit.getValue(), 730);
    }

    @Test
    void retentionZeroMeansKeepForever() {
        props.getRetention().setLoginLogDays(0);
        props.getRetention().setAuditLogDays(0);
        props.getRetention().setLoginGuardDays(0);

        job.run();

        verify(guardMapper, never()).delete(any());
        verify(loginLogMapper, never()).delete(any());
        verify(memberLoginLogMapper, never()).delete(any());
        verify(auditLogMapper, never()).delete(any());
        verify(tokenService).purgeExpiredRefreshTokens(); // 不受保留期影响：过期即无用
    }

    @Test
    void aLockedRowSurvivesTheGuardPurge() {
        when(guardMapper.delete(any())).thenReturn(2);

        assertEquals(2, job.purgeStaleLoginGuards());

        ArgumentCaptor<Wrapper<SysLoginGuard>> wrapper = wrapperCaptor();
        verify(guardMapper).delete(wrapper.capture());
        String sql = TestSupport.sql(wrapper.getValue());
        assertTrue(sql.contains("locked_until IS NULL") && sql.contains("locked_until <"), sql);
    }

    @Test
    void oneFailingStepDoesNotStopTheOthers() {
        when(guardMapper.delete(any())).thenThrow(new IllegalStateException("db hiccup"));
        when(auditLogMapper.delete(any())).thenReturn(12);

        job.run(); // 不抛

        verify(tokenService).purgeExpiredRefreshTokens();
        verify(loginLogMapper).delete(any());
        verify(memberLoginLogMapper).delete(any());
        verify(auditLogMapper).delete(any());
    }

    @Test
    void aFailingTokenPurgeStillLetsTheLogTablesBeCleaned() {
        doThrow(new IllegalStateException("db hiccup")).when(tokenService).purgeExpiredRefreshTokens();

        job.run();

        verify(loginLogMapper).delete(any());
        verify(auditLogMapper).delete(any());
    }
}
