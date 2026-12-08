package com.iambase.maintenance;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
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
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.function.IntSupplier;

/**
 * 每日维护：把「只增不减」的数据清掉。全部是删除过期行，幂等；多实例各自跑也只是
 * 重复删同一批行，无需加锁。每一步互相隔离，一步失败不影响其余步骤。
 *
 * <ul>
 *   <li>过期的 refresh token：只在被使用 / 被吊销时删除，用户直接关掉浏览器的那些永远留着</li>
 *   <li>sys_login_guard 里「有失败计数但未锁定」的行：锁定的行解锁时即删，剩下的是打错过的账号名</li>
 *   <li>登录日志、操作审计日志：登录失败不经过认证，不设保留期等于允许任何人把表刷大</li>
 * </ul>
 *
 * <p>保留天数见 {@code iam.retention.*}，0 表示该项永不清理（不发 DELETE）。</p>
 */
@Slf4j
@Component
public class HousekeepingJob {

    private final TokenService tokenService;
    private final SysLoginGuardMapper guardMapper;
    private final SysLoginLogMapper loginLogMapper;
    private final MemberLoginLogMapper memberLoginLogMapper;
    private final SysAuditLogMapper auditLogMapper;
    private final IamProperties props;

    public HousekeepingJob(TokenService tokenService, SysLoginGuardMapper guardMapper,
                           SysLoginLogMapper loginLogMapper, MemberLoginLogMapper memberLoginLogMapper,
                           SysAuditLogMapper auditLogMapper, IamProperties props) {
        this.tokenService = tokenService;
        this.guardMapper = guardMapper;
        this.loginLogMapper = loginLogMapper;
        this.memberLoginLogMapper = memberLoginLogMapper;
        this.auditLogMapper = auditLogMapper;
        this.props = props;
    }

    /** 每天低峰执行一次 */
    @Scheduled(cron = "${iam.housekeeping-cron:0 17 3 * * *}")
    public void run() {
        runStep("过期 refresh token", () -> {
            tokenService.purgeExpiredRefreshTokens();
            return 0;
        });
        runStep("未锁定的登录失败计数", this::purgeStaleLoginGuards);
        int loginLogDays = props.getRetention().getLoginLogDays();
        runStep("管理员登录日志", () -> purgeOlderThan(loginLogMapper, SysLoginLog::getCreatedAt, loginLogDays));
        runStep("会员登录日志", () -> purgeOlderThan(memberLoginLogMapper, MemberLoginLog::getCreatedAt, loginLogDays));
        runStep("操作审计日志", () -> purgeOlderThan(auditLogMapper, SysAuditLog::getCreatedAt,
                props.getRetention().getAuditLogDays()));
    }

    /** 删除 updated_at 早于保留期、且当前未处于锁定中的失败计数行 */
    int purgeStaleLoginGuards() {
        int days = props.getRetention().getLoginGuardDays();
        if (days <= 0) {
            return 0;
        }
        LocalDateTime now = LocalDateTime.now();
        return guardMapper.delete(Wrappers.<SysLoginGuard>lambdaQuery()
                .lt(SysLoginGuard::getUpdatedAt, now.minusDays(days))
                .and(w -> w.isNull(SysLoginGuard::getLockedUntil).or().lt(SysLoginGuard::getLockedUntil, now)));
    }

    /** 删除 time 列早于保留期的行；保留期为 0 的项直接跳过 */
    private <T> int purgeOlderThan(BaseMapper<T> mapper, SFunction<T, ?> timeColumn, int retentionDays) {
        if (retentionDays <= 0) {
            return 0;
        }
        LambdaQueryWrapper<T> olderThan = Wrappers.<T>lambdaQuery()
                .lt(timeColumn, LocalDateTime.now().minusDays(retentionDays));
        return mapper.delete(olderThan);
    }

    private void runStep(String what, IntSupplier step) {
        try {
            int removed = step.getAsInt();
            if (removed > 0) {
                log.info("每日维护：{} 清理了 {} 行", what, removed);
            }
        } catch (RuntimeException e) {
            log.error("每日维护失败: {}", what, e);
        }
    }
}
