package com.iambase.common;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 管理域密码强度规则：8-32 位，大写/小写/数字/符号至少三类 */
class StrongPasswordTest {

    private final StrongPassword.Validator validator = new StrongPassword.Validator();

    @Test
    void nullSkippedIsRequiredHandledByNotBlank() {
        assertTrue(validator.isValid(null, null));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Abcdefg1",      // 小写+大写+数字
            "abcdefg!1",     // 小写+符号+数字
            "12345678_ab",   // 数字+符号+小写
            "Aa1!aaaa",      // 四类
            "Aa1!" + "xxxxxxxxxxxxxxxxxxxxxxxxxxxx", // 32 位上限
    })
    void strongPasswordsAccepted(String pwd) {
        assertTrue(validator.isValid(pwd, null), pwd);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Abc123",        // 太短（6 位）
            "12345678",      // 单类
            "abcdefgh",      // 单类
            "ABCDEFG1",      // 两类（大写+数字）——不足三类
            "abcdefg1",      // 两类（小写+数字）——不足三类
            "        ",      // 空白
            "Aa1!xxxxxxxxxxxxxxxxxxxxxxxxxxxxx", // 33 位超长
    })
    void weakPasswordsRejected(String pwd) {
        assertFalse(validator.isValid(pwd, null), pwd);
    }
}
