package com.iambase.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JacksonConfigTest {

    /** 模拟 Spring Boot 自动装配：customizer 应用到 builder 后构建 ObjectMapper */
    private static ObjectMapper newObjectMapper() {
        Jackson2ObjectMapperBuilder builder = Jackson2ObjectMapperBuilder.json();
        new JacksonConfig().jsonFormatCustomizer().customize(builder);
        return builder.build();
    }

    private final ObjectMapper mapper = newObjectMapper();

    @Test
    void serializesLocalDateTimeWithoutIsoTDelimiter() throws Exception {
        LocalDateTime time = LocalDateTime.of(2026, 12, 7, 8, 59, 58);
        assertEquals("\"2026-12-07 08:59:58\"", mapper.writeValueAsString(time));
    }

    @Test
    void deserializesPlainDateTimeString() throws Exception {
        assertEquals(LocalDateTime.of(2026, 12, 7, 8, 59, 58),
                mapper.readValue("\"2026-12-07 08:59:58\"", LocalDateTime.class));
    }

    @Test
    void serializesSnowflakeLongIdAsString() throws Exception {
        // 19 位雪花 id，超出 JS 安全整数范围，必须原样保留每一位
        long snowflake = 2128686249549824001L;
        assertEquals("\"2128686249549824001\"", mapper.writeValueAsString(snowflake));
    }

    @Test
    void primitiveLongStaysNumeric() throws Exception {
        // PageResult.total 等计数用原生 long，保持 JSON 数字供分页组件使用
        record Page(long total) {}
        assertEquals("{\"total\":3}", mapper.writeValueAsString(new Page(3)));
    }

    @Test
    void deserializesStringIdBackToLong() throws Exception {
        // 前端拿到字符串 id 后原样回传，Jackson 默认 coercion 应能还原
        assertEquals(2128686249549824001L,
                mapper.readValue("\"2128686249549824001\"", Long.class));
    }
}
