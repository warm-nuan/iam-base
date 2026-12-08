package com.iambase.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Properties;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 配置约定：与安全相关的默认值，以及 application*.yml 不得在 dev 之外开启短信验证码回显。
 */
class IamPropertiesTest {

    private static Properties yaml(String name) {
        YamlPropertiesFactoryBean factory = new YamlPropertiesFactoryBean();
        factory.setResources(new ClassPathResource(name));
        Properties props = factory.getObject();
        if (props == null) {
            throw new IllegalStateException("加载失败: " + name);
        }
        return props;
    }

    private static IamProperties bind(Properties props) {
        return new Binder(new MapConfigurationPropertySource(props))
                .bind("iam", Bindable.of(IamProperties.class)).get();
    }

    @Test
    void hardeningDefaults() {
        IamProperties props = new IamProperties();
        assertFalse(props.getSms().isEchoCode(), "短信验证码回显默认必须关闭");
        assertEquals(6, props.getLogin().getMaxFailAttempts());
        assertEquals(Duration.ofHours(2), props.getLogin().getLockDuration());
        assertEquals(1, props.getLogin().getCaptchaAfterFailures());
        assertEquals("123456", props.getLogin().getDefaultPassword());
        assertEquals(Path.of("config/keys"), props.getKeysDir());
    }

    @Test
    void abuseProtectionDefaults() {
        IamProperties.Login login = new IamProperties().getLogin();
        // 来源维度比账号维度宽得多：共享出口（公司 NAT）下的正常输错不该被误伤
        assertEquals(30, login.getIpMaxFailures());
        assertEquals(Duration.ofMinutes(10), login.getIpFailWindow());
        assertEquals(6, new IamProperties().getSms().getDailyLimit(), "每个手机号每天的验证码条数上限");

        IamProperties.Retention retention = new IamProperties().getRetention();
        assertEquals(180, retention.getLoginLogDays());
        assertEquals(730, retention.getAuditLogDays());
        assertEquals(30, retention.getLoginGuardDays());
    }

    @Test
    void tokenTtlDefaults() {
        IamProperties.Token token = new IamProperties().getToken();
        assertEquals(Duration.ofHours(2), token.getAdminAccessTtl());
        assertEquals(Duration.ofDays(7), token.getAdminRefreshTtl());
        assertEquals(Duration.ofHours(12), token.getMemberAccessTtl());
        assertEquals(Duration.ofDays(30), token.getMemberRefreshTtl());
    }

    @Test
    void applicationYamlBindsToPropertiesWithExpectedValues() {
        IamProperties props = bind(yaml("application.yml"));

        assertFalse(props.getSms().isEchoCode(), "非 dev 配置不得回显短信验证码");
        assertEquals(1, props.getLogin().getCaptchaAfterFailures());
        assertEquals(6, props.getLogin().getMaxFailAttempts());
        assertEquals(Duration.ofHours(2), props.getLogin().getLockDuration());
        assertEquals("123456", props.getLogin().getDefaultPassword());
        assertEquals(Duration.ofHours(2), props.getToken().getAdminAccessTtl());
        assertEquals(Duration.ofDays(30), props.getToken().getMemberRefreshTtl());
        assertEquals("", props.getWechat().getAppid(), "微信登录默认未启用");
        assertTrue(props.getWechat().isAutoRegister());
        // application.yml 显式写出的防护参数
        assertEquals(30, props.getLogin().getIpMaxFailures());
        assertEquals(Duration.ofMinutes(10), props.getLogin().getIpFailWindow());
        assertEquals(2, props.getLogin().getLockDuration().toHours());
    }

    @Test
    void devProfileOnlyRelaxesTheLocalDebuggingLimits() {
        IamProperties dev = bind(yaml("application-dev.yml"));
        // dev 是 mock 短信通道：同一个测试号码会被反复发送，日上限放宽
        assertTrue(dev.getSms().getDailyLimit() > 6);
        // 账号锁定 / 来源限流属于安全默认值，dev 也不放宽
        assertEquals(Duration.ofHours(2), dev.getLogin().getLockDuration());
        assertEquals(30, dev.getLogin().getIpMaxFailures());
    }

    @Test
    void smsEchoCodeIsOnlyEnabledUnderDevProfile() throws Exception {
        Path resources = Path.of("src/main/resources");
        // 从其它目录运行时无法枚举配置文件：跳过（上面的用例已覆盖 application.yml 本身）
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isDirectory(resources));
        try (Stream<Path> files = Files.list(resources)) {
            for (Path file : files.filter(p -> p.getFileName().toString().matches("application.*\\.ya?ml")).toList()) {
                String name = file.getFileName().toString();
                YamlPropertiesFactoryBean factory = new YamlPropertiesFactoryBean();
                factory.setResources(new org.springframework.core.io.FileSystemResource(file));
                Properties props = factory.getObject();
                String echo = props == null ? null : props.getProperty("iam.sms.echo-code");
                if ("application-dev.yml".equals(name)) {
                    assertEquals("true", echo, "dev 配置应开启回显方便本地联调");
                } else {
                    assertNotEquals("true", echo, name + " 开启了 iam.sms.echo-code，生产必须保持 false");
                }
            }
        }
    }
}
