package com.iambase.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;
import java.time.Duration;

@Data
@ConfigurationProperties(prefix = "iam")
public class IamProperties {

    /** JWT 签名密钥的存放目录（首次启动自动生成，需加入 .gitignore） */
    private Path keysDir = Path.of("config/keys");

    private Token token = new Token();
    private Sms sms = new Sms();
    private Wechat wechat = new Wechat();
    private Login login = new Login();

    @Data
    public static class Login {
        /** 连续密码错误达到该次数后锁定账号 */
        private int maxFailAttempts = 6;

        /** 锁定时长；到期自动解锁 */
        private Duration lockDuration = Duration.ofHours(24);

        /** 连续密码错误达到该次数后，登录需先通过滑块验证码；0 = 每次登录都要 */
        private int captchaAfterFailures = 1;

        /** 初始默认密码：仍以此密码登录的账号会收到 mustChangePassword=true，前端强制改密；置空关闭该策略 */
        private String defaultPassword = "123456";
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
    }

    @Data
    public static class Wechat {
        private String appid = "";
        private String secret = "";
        /** 首次微信登录时是否自动注册会员 */
        private boolean autoRegister = true;
    }
}
