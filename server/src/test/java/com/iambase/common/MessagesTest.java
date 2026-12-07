package com.iambase.common;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.ResourceBundleMessageSource;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 业务消息本地化：与 Spring Boot 同口径加载 messages*.properties，
 * 验证中英解析、时长 choice 分支与词条缺失回退。
 */
class MessagesTest {

    private final Messages messages;

    MessagesTest() {
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasename("messages");
        source.setDefaultEncoding("UTF-8");
        source.setFallbackToSystemLocale(false);
        messages = new Messages(source);
    }

    @AfterEach
    void resetLocale() {
        LocaleContextHolder.resetLocaleContext();
    }

    @Test
    void resolvesChineseByDefault() {
        LocaleContextHolder.setLocale(Locale.SIMPLIFIED_CHINESE);
        String msg = messages.resolve(new BizException("账号或密码错误，已连续失败 2/6 次…",
                "login.badCredentials", 2, 6, 24L, 0L));
        assertEquals("账号或密码错误，已连续失败 2/6 次，连续失败 6 次将锁定账号 24 小时", msg);
    }

    @Test
    void resolvesEnglishViaLocale() {
        LocaleContextHolder.setLocale(Locale.ENGLISH);
        String msg = messages.resolve(new BizException("账号或密码错误，已连续失败 2/6 次…",
                "login.badCredentials", 2, 6, 24L, 0L));
        assertEquals("Invalid username or password — 2 of 6 consecutive failures. "
                + "After 6 failures the account locks for 24 hours", msg);
    }

    @Test
    void hourAndMinuteChoiceBranches() {
        LocaleContextHolder.setLocale(Locale.ENGLISH);
        // 分钟配置（小时数为 0）走分钟分支
        String minutes = messages.resolve(new BizException("…", "login.locked", 6, 0L, 30L));
        assertTrue(minutes.contains("30 minutes"), minutes);
        // 小时配置走小时分支
        String hours = messages.resolve(new BizException("…", "login.locked", 6, 24L, 0L));
        assertTrue(hours.contains("24 hours"), hours);
    }

    @Test
    void lockedRemainingTomorrowFlag() {
        LocaleContextHolder.setLocale(Locale.SIMPLIFIED_CHINESE);
        String msg = messages.resolve(new BizException("…",
                "login.lockedRemaining", 23L, 5L, "08:00", 1));
        assertEquals("密码错误次数过多，账号已锁定，剩余 23 小时 5 分钟（明日 08:00 自动解锁）", msg);

        LocaleContextHolder.setLocale(Locale.ENGLISH);
        String en = messages.resolve(new BizException("…",
                "login.lockedRemaining", 0L, 6L, "23:30", 0));
        assertEquals("Too many failed passwords — account locked, 6 minutes left (auto-unlocks at 23:30)", en);
    }

    @Test
    void fallsBackToLiteralWhenKeyMissing() {
        LocaleContextHolder.setLocale(Locale.ENGLISH);
        BizException e = new BizException("中文兜底文案", "no.such.key");
        assertEquals("中文兜底文案", messages.resolve(e));
    }

    @Test
    void unkeyedExceptionKeepsMessage() {
        LocaleContextHolder.setLocale(Locale.ENGLISH);
        assertEquals("用户名已存在", messages.resolve(new BizException("用户名已存在")));
    }
}
