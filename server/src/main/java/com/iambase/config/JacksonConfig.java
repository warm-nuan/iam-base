package com.iambase.config;

import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import com.fasterxml.jackson.datatype.jsr310.deser.LocalDateTimeDeserializer;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateTimeSerializer;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * JSON 序列化的两条全局约定：
 *
 * 1. JSR-310 时间字段输出 yyyy-MM-dd HH:mm:ss。spring.jackson.date-format
 *    只作用于 java.util.Date，对 LocalDateTime 无效，缺省会按 ISO 输出
 *    （如 2026-12-07T08:59:58，页面时间带 "T" 即来源于此）。
 *
 * 2. 包装类型 Long 一律输出为字符串。雪花 id 有 19 位，超出 JS Number 的
 *    安全整数上限（2^53-1 = 9007199254740991），按数字返回会被浏览器静默
 *    改成错误值（2128686249549824001 → …400），前端再回传就查无此记录
 *    （「编辑/删除提示记录不存在」的根因）。原生 long 保持数字——
 *    PageResult.total 等计数场景仍是 number，因此约定：id 用 Long、计数用 long。
 *    前端回传字符串 id 时 Jackson 默认可 coercion 回 Long，无需额外反序列化器。
 */
@Configuration
public class JacksonConfig {

    /** 统一的日期时间格式 */
    public static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Bean
    public Jackson2ObjectMapperBuilderCustomizer jsonFormatCustomizer() {
        return builder -> builder
                .serializerByType(Long.class, ToStringSerializer.instance)
                .serializerByType(LocalDateTime.class, new LocalDateTimeSerializer(DATE_TIME))
                .deserializerByType(LocalDateTime.class, new LocalDateTimeDeserializer(DATE_TIME));
    }
}
