package com.iambase.testutil;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.AbstractWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.iambase.common.Messages;
import com.iambase.modules.member.entity.MemberAuth;
import com.iambase.modules.member.entity.MemberLoginLog;
import com.iambase.modules.member.entity.MemberUser;
import com.iambase.modules.system.entity.SysAuditLog;
import com.iambase.modules.system.entity.SysLoginLog;
import com.iambase.modules.system.entity.SysMenu;
import com.iambase.modules.system.entity.SysRefreshToken;
import com.iambase.modules.system.entity.SysRole;
import com.iambase.modules.system.entity.SysRoleMenu;
import com.iambase.modules.system.entity.SysUser;
import com.iambase.modules.system.entity.SysUserRole;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.core.io.ClassPathResource;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

/**
 * 单元测试公用工具（非测试类）。
 *
 * <p>MyBatis-Plus 的 lambda 条件（{@code Wrappers.lambdaQuery().eq(Entity::getField, v)}）
 * 只有在实体元数据初始化之后才能把方法引用解析成列名——真实应用里由 Mapper 扫描完成，
 * 单测没有数据源，这里在类加载时统一初始化，之后即可通过 {@link #sql} / {@link #params}
 * 断言服务层交给 Mapper（mock）的查询条件。</p>
 */
public final class TestSupport {

    static {
        for (Class<?> entity : List.of(SysRefreshToken.class, SysUser.class, SysUserRole.class,
                SysMenu.class, SysRole.class, SysRoleMenu.class, SysAuditLog.class, SysLoginLog.class,
                MemberUser.class, MemberAuth.class, MemberLoginLog.class)) {
            TableInfoHelper.initTableInfo(
                    new MapperBuilderAssistant(new MybatisConfiguration(), ""), entity);
        }
    }

    private TestSupport() {}

    /** 触发实体元数据初始化（任何用到 lambda 条件断言的测试在 @BeforeEach 调一次即可） */
    public static void initEntityMetadata() {}

    private static AbstractWrapper<?, ?, ?> wrapper(Object wrapper) {
        if (!(wrapper instanceof AbstractWrapper<?, ?, ?> abstractWrapper)) {
            throw new IllegalArgumentException("不是 MyBatis-Plus 查询条件: " + wrapper);
        }
        return abstractWrapper;
    }

    /** 查询条件的 SQL 片段，如 {@code (token_hash = #{...} AND user_id = #{...})} */
    public static String sql(Object wrapper) {
        initEntityMetadata();
        return wrapper(wrapper).getSqlSegment();
    }

    /** 查询条件绑定的参数值（已剥掉占位符，LIKE 的值带 % 定界符） */
    public static Collection<Object> params(Object wrapper) {
        initEntityMetadata();
        AbstractWrapper<?, ?, ?> w = wrapper(wrapper);
        w.getSqlSegment();
        return w.getParamNameValuePairs().values();
    }

    /** 与 Spring Boot 同口径加载 messages*.properties 的 Messages（测试里直接 new） */
    public static Messages messages() {
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasename("messages");
        source.setDefaultEncoding("UTF-8");
        source.setFallbackToSystemLocale(false);
        return new Messages(source);
    }

    /**
     * 生产默认语言，取自 application.yml 的 {@code spring.web.locale}（真实应用靠它决定
     * 「不带 Accept-Language 时用哪种语言」）。
     *
     * <p>凡是不经过 DispatcherServlet、直接调用 {@link GlobalExceptionHandler} /
     * {@link AuthInterceptor} 这类写响应组件的单测，必须在 @BeforeEach 里
     * {@code LocaleContextHolder.setLocale(TestSupport.defaultLocale())}：否则
     * {@link Messages#resolve} 退到 JVM 默认语言，断言的中文文案在英文系统的 CI 上会变成英文。</p>
     */
    public static Locale defaultLocale() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yml"));
        Properties props = yaml.getObject();
        String locale = props == null ? null : props.getProperty("spring.web.locale");
        if (locale == null || locale.isBlank()) {
            throw new IllegalStateException("application.yml 未配置 spring.web.locale：业务文案的默认语言不明确");
        }
        return Locale.forLanguageTag(locale.trim());
    }

    public static String sha256Hex(String raw) throws Exception {
        return java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256")
                        .digest(raw.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }
}
