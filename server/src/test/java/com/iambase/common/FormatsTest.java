package com.iambase.common;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 联系字段格式约定：前端表单同构镜像了同一组正则，这里是后端的唯一事实来源。
 */
class FormatsTest {

    private static final Pattern PHONE = Pattern.compile(Formats.PHONE);
    private static final Pattern EMAIL = Pattern.compile(Formats.EMAIL);

    @ParameterizedTest
    @ValueSource(strings = {
            "",                      // 未填写
            "13812345678",           // 大陆手机号
            "19912345678",           // 19 号段
            "+8613812345678",        // 显式国家码
            "+1234567",              // E.164 最短：+ 后 7 位
            "+123456789012345",      // E.164 最长：+ 后 15 位
    })
    void acceptsValidContactPhones(String phone) {
        assertTrue(PHONE.matcher(phone).matches(), phone);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "23812345678",           // 不以 1 开头
            "12812345678",           // 第二位不在 3-9
            "1381234567",            // 10 位
            "138123456789",          // 12 位
            "8613812345678",         // 国际号码缺 +
            "+012345678",            // 国家码不能以 0 开头
            "+123456",               // + 后不足 7 位
            "+1234567890123456",     // + 后超过 15 位
            "+",                    // 只有加号
            " 13812345678",          // 首尾空白
            "13812345678 ",
            "138 1234 5678",         // 含空白
            "13812345678x",
    })
    void rejectsInvalidContactPhones(String phone) {
        assertFalse(PHONE.matcher(phone).matches(), phone);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "a@b.co", "user.name+tag@sub.example.org", "a-b_c.d@e.f.gh"})
    void acceptsValidEmails(String email) {
        assertTrue(EMAIL.matcher(email).matches(), email);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "a@b",                   // 缺顶级域
            "@b.c",                  // 缺本地部分
            "a@.c",                  // 域名段为空
            "a@b.",                  // 顶级域为空
            "a b@c.d",               // 本地部分含空白
            "a@b c.d",               // 域名含空白
            "a@@b.c",                // 多个 @
            "ab.c",                  // 没有 @
            "a@b@c.d",
    })
    void rejectsInvalidEmails(String email) {
        assertFalse(EMAIL.matcher(email).matches(), email);
    }

    @org.junit.jupiter.api.Test
    void wholeStringMustMatchNotJustAPrefix() {
        // @Pattern 走 matches()：整串都得满足，前后夹带字符都不行
        assertFalse(PHONE.matcher("x13812345678y").matches());
        assertFalse(EMAIL.matcher("x a@b.co").matches());
        assertFalse(EMAIL.matcher("a@b.co ").matches());
    }
}
