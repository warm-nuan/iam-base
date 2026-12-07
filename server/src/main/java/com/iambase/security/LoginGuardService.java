package com.iambase.security;

import com.iambase.common.ApiCodes;
import com.iambase.common.BizException;
import com.iambase.config.IamProperties;
import com.iambase.modules.captcha.SlideCaptchaService;
import com.iambase.modules.system.entity.SysLoginGuard;
import com.iambase.modules.system.mapper.SysLoginGuardMapper;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 登录失败保护（管理员 / 会员两域共用）：
 *  - 连续密码错误达到 iam.login.captcha-after-failures（默认 1）次后，登录需先通过滑块验证码
 *  - 达到 iam.login.max-fail-attempts（默认 6）次后锁定账号 iam.login.lock-duration（默认 24 小时）
 *  - 锁定到期在下一次登录时自动解除；登录成功 / 管理端解锁 / 重置密码会清空计数
 *
 * 计数持久化在 sys_login_guard 表（key = admin:用户名 / member:手机号等标识），
 * 重启不丢、多实例安全；账号不存在时同样计数，避免可被探测差异。
 */
@Service
public class LoginGuardService {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final SysLoginGuardMapper guardMapper;
    private final IamProperties props;
    private final SlideCaptchaService captchaService;

    public LoginGuardService(SysLoginGuardMapper guardMapper, IamProperties props,
                             SlideCaptchaService captchaService) {
        this.guardMapper = guardMapper;
        this.props = props;
        this.captchaService = captchaService;
    }

    public static String adminKey(String username) {
        return "admin:" + username;
    }

    public static String memberKey(String identifier) {
        return "member:" + identifier;
    }

    /**
     * 登录入口统一调用：锁定检查 + 按需校验滑块验证码。
     * 已锁定抛 423；需要验证码而未提交/未通过时抛 4001/4002。
     */
    public void checkAndVerifyCaptcha(String guardKey, SlideCaptchaService.Attempt captcha) {
        int failCount = check(guardKey);
        if (failCount >= props.getLogin().getCaptchaAfterFailures()) {
            captchaService.verify(captcha);
        }
    }

    /** 返回当前连续失败次数；锁已到期则惰性清除（自动解锁）并返回 0 */
    public int check(String guardKey) {
        SysLoginGuard guard = guardMapper.selectById(guardKey);
        if (guard == null) {
            return 0;
        }
        LocalDateTime until = guard.getLockedUntil();
        if (until != null) {
            LocalDateTime now = LocalDateTime.now();
            if (until.isAfter(now)) {
                throw lockedMessage(now, until);
            }
            guardMapper.deleteById(guardKey);
            return 0;
        }
        return guard.getFailCount() == null ? 0 : guard.getFailCount();
    }

    /** 密码错误后调用：累加计数并在达到阈值时锁定；返回应抛给前端的异常 */
    public BizException onPasswordFail(String guardKey) {
        guardMapper.incrementFail(guardKey);
        SysLoginGuard guard = guardMapper.selectById(guardKey);
        int count = guard == null || guard.getFailCount() == null ? 0 : guard.getFailCount();
        int max = props.getLogin().getMaxFailAttempts();
        long[] lock = lockValue();
        if (count >= max) {
            LocalDateTime until = LocalDateTime.now().plus(props.getLogin().getLockDuration());
            guardMapper.lock(guardKey, until);
            return new BizException(ApiCodes.ACCOUNT_LOCKED,
                    "密码连续错误 " + max + " 次，账号已锁定 " + lockText()
                            + "，到期自动解锁，也可联系管理员提前解锁",
                    "login.locked", max, lock[0], lock[1]);
        }
        return new BizException("账号或密码错误，已连续失败 " + count + "/" + max
                + " 次，连续失败 " + max + " 次将锁定账号 " + lockText(),
                "login.badCredentials", count, max, lock[0], lock[1]);
    }

    /** 登录成功 / 管理端解锁 / 重置密码后清空计数 */
    public void clear(String guardKey) {
        guardMapper.deleteById(guardKey);
    }

    /** 锁定中的提示（中文兜底文案 + 词条参数：剩余时长与自动解锁时刻） */
    private BizException lockedMessage(LocalDateTime now, LocalDateTime until) {
        Duration remaining = Duration.between(now, until);
        long hours = remaining.toHours();
        long minutes = hours > 0 ? remaining.toMinutesPart() : remaining.toMinutesPart() + 1;
        String day = until.toLocalDate().isAfter(LocalDate.now()) ? "明日 " : "";
        return new BizException(ApiCodes.ACCOUNT_LOCKED,
                "密码错误次数过多，账号已锁定，剩余 " + (hours > 0 ? hours + " 小时 " + minutes + " 分钟" : minutes + " 分钟")
                        + "（" + day + until.format(TIME) + " 自动解锁）",
                "login.lockedRemaining", hours, minutes, until.format(TIME),
                until.toLocalDate().isAfter(LocalDate.now()) ? 1 : 0);
    }

    /** 锁定时长词条参数：{小时数, 分钟数}，二者恰一个非零（单位由 choice 分支选择） */
    private long[] lockValue() {
        Duration d = props.getLogin().getLockDuration();
        return d.toHours() >= 1 ? new long[]{d.toHours(), 0} : new long[]{0, Math.max(1, d.toMinutes())};
    }

    private String lockText() {
        Duration d = props.getLogin().getLockDuration();
        return d.toHours() >= 1 ? d.toHours() + " 小时" : d.toMinutes() + " 分钟";
    }
}
