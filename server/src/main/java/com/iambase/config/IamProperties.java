package com.iambase.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

@Data
@ConfigurationProperties(prefix = "iam")
public class IamProperties {

    /** JWT 签名密钥的存放目录（首次启动自动生成，需加入 .gitignore） */
    private Path keysDir = Path.of("config/keys");

    private Token token = new Token();
    private Sms sms = new Sms();
    private Wechat wechat = new Wechat();
    private Login login = new Login();
    private Cors cors = new Cors();
    private Retention retention = new Retention();

    @Data
    public static class Login {
        /** 连续密码错误达到该次数后锁定账号 */
        private int maxFailAttempts = 6;

        /**
         * 账号锁定时长；到期自动解锁。默认 2 小时：锁定是按账号名计数的，
         * 任何人不需密码就能把某个账号（比如内置 admin）锁住，锁得越久越容易被当成拒绝服务的手段。
         */
        private Duration lockDuration = Duration.ofHours(2);

        /**
         * 来源 IP 维度：同一个 IP 在 ip-fail-window 内登录失败（任何原因：密码错、验证码没过、账号已锁）
         * 达到这么多次后，后续登录请求直接拒绝、不再计数也不再写登录日志。
         * 作用有二——挡住单一来源的批量撞库，并给「随机用户名撞登录」刷登录日志 / 锁定表的行为封顶。
         * 默认 30 次 / 10 分钟，比单账号的 6 次宽得多：共享出口（公司 NAT）下的正常 typo 不会误伤；
         * 停手后窗口滑过即自动恢复。0 = 关闭。
         */
        private int ipMaxFailures = 30;

        private Duration ipFailWindow = Duration.ofMinutes(10);

        /** 连续密码错误达到该次数后，登录需先通过滑块验证码；0 = 每次登录都要 */
        private int captchaAfterFailures = 1;

        /** 初始默认密码：仍以此密码登录的账号会收到 mustChangePassword=true，前端强制改密；置空关闭该策略 */
        private String defaultPassword = "123456";
    }

    @Data
    public static class Cors {
        /**
         * 允许跨域访问的来源（Spring allowedOriginPatterns，支持通配，如 https://*.example.com）。
         * 默认放开：认证走 Authorization 头、不用 cookie，跨站页面拿不到 token，通配是安全的。
         * 生产建议收敛到自己的前端域名，例如 IAM_CORS_ALLOWED_ORIGIN_PATTERNS=https://console.example.com。
         */
        private List<String> allowedOriginPatterns = List.of("*");
    }

    @Data
    public static class Retention {
        /**
         * 登录日志（管理员 + 会员）保留天数，过期部分每天清理一次。0 = 永不清理。
         * 登录失败也留痕，且不经过认证，不设保留期就等于允许任何人把表刷大。
         */
        private int loginLogDays = 180;

        /** 操作审计日志保留天数；0 = 永不清理。有合规留存要求的部署按需调大或先归档 */
        private int auditLogDays = 730;

        /**
         * sys_login_guard 里「有失败计数但从未锁定」的行保留天数（按 updated_at）；0 = 永不清理。
         * 锁定行在解锁时即删除；剩下的都是打错过的账号名，其中大量根本不存在。
         */
        private int loginGuardDays = 30;
    }

    @Data
    public static class Token {
        private Duration adminAccessTtl = Duration.ofHours(2);
        private Duration adminRefreshTtl = Duration.ofDays(7);
        private Duration memberAccessTtl = Duration.ofHours(12);
        private Duration memberRefreshTtl = Duration.ofDays(30);
    }

    @Data
    public static class Sms {
        /** true 时验证码回显在发送接口响应里，仅限本地联调 */
        private boolean echoCode = false;

        /**
         * 同一手机号在 24 小时内最多发送几条验证码（防短信轰炸：只有 60 秒重发间隔的话，
         * 一个号码一天仍能被刷 1440 条）。0 = 不限。
         */
        private int dailyLimit = 6;
    }

    @Data
    public static class Wechat {
        private String appid = "";
        private String secret = "";
        /** 首次微信登录时是否自动注册会员 */
        private boolean autoRegister = true;
    }
}
