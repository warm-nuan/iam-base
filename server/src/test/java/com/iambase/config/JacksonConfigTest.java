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
        new JacksonConfig().localDateTimeFormatCustomizer().customize(builder);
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
}
