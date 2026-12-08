package com.iambase.testutil;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.iambase.common.GlobalExceptionHandler;
import com.iambase.config.JacksonConfig;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;

import java.util.Locale;
import java.util.Properties;

/** 控制器层测试的公共装配：standalone MockMvc + 生产同款的 JSON 约定、统一异常出口与默认语言 */
public final class ControllerTestSupport {

    private static final ObjectMapper MAPPER = mapper();

    private ControllerTestSupport() {}

    private static ObjectMapper mapper() {
        Jackson2ObjectMapperBuilder builder = Jackson2ObjectMapperBuilder.json();
        new JacksonConfig().jsonFormatCustomizer().customize(builder);
        return builder.build();
    }

    /**
     * 只装配被测控制器（依赖用 mock 传入），挂上真实的 {@link GlobalExceptionHandler} 与
     * {@link JacksonConfig}（Long 输出为字符串、LocalDateTime 输出 yyyy-MM-dd HH:mm:ss），
     * 这样断言到的 JSON 形状与真实应用一致。Bean Validation 默认开启。
     *
     * <p>默认语言与生产一致：真实应用由 {@code spring.web.locale}（application.yml，zh-CN）
     * 决定「不带 Accept-Language 时用哪种语言」，standalone MockMvc 没有这一层（会退到 JVM
     * 默认语言，随机器而变），所以这里读同一个配置项补上。</p>
     */
    public static MockMvc mockMvc(Object... controllers) {
        return MockMvcBuilders.standaloneSetup(controllers)
                .setMessageConverters(new MappingJackson2HttpMessageConverter(MAPPER))
                .setControllerAdvice(new GlobalExceptionHandler(TestSupport.messages()))
                .addInterceptors(new DefaultLocaleInterceptor(defaultLocale()))
                .build();
    }

    public static String json(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static Locale defaultLocale() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yml"));
        Properties props = yaml.getObject();
        String locale = props == null ? null : props.getProperty("spring.web.locale");
        if (locale == null || locale.isBlank()) {
            throw new IllegalStateException("application.yml 未配置 spring.web.locale：业务文案的默认语言不明确");
        }
        return Locale.forLanguageTag(locale.trim());
    }

    /** 模拟 {@code spring.web.locale}：请求没带 Accept-Language 时按配置的默认语言解析文案 */
    private record DefaultLocaleInterceptor(Locale locale) implements HandlerInterceptor {
        @Override
        public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
            if (request.getHeader("Accept-Language") == null) {
                LocaleContextHolder.setLocale(locale());
            }
            return true;
        }

        @Override
        public void postHandle(HttpServletRequest request, HttpServletResponse response, Object handler,
                               ModelAndView modelAndView) {
        }
    }
}
