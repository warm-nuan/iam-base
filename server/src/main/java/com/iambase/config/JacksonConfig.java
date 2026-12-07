package com.iambase.config;

import com.fasterxml.jackson.datatype.jsr310.deser.LocalDateTimeDeserializer;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateTimeSerializer;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * JSR-310 时间字段的全局 JSON 格式：yyyy-MM-dd HH:mm:ss。
 * spring.jackson.date-format 只作用于 java.util.Date，对 LocalDateTime 无效，
 * 缺省会按 ISO 输出（如 2026-12-07T08:59:58，页面时间带 "T" 即来源于此），
 * 这里统一覆盖序列化与反序列化。
 */
@Configuration
public class JacksonConfig {

    /** 统一的日期时间格式 */
    public static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Bean
    public Jackson2ObjectMapperBuilderCustomizer localDateTimeFormatCustomizer() {
        return builder -> builder
                .serializerByType(LocalDateTime.class, new LocalDateTimeSerializer(DATE_TIME))
                .deserializerByType(LocalDateTime.class, new LocalDateTimeDeserializer(DATE_TIME));
    }
}
