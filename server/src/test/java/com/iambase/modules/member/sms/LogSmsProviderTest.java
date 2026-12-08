package com.iambase.modules.member.sms;

import com.iambase.config.IamProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 日志短信通道：验证码等效于一次性密码，默认只写脱敏值 */
@ExtendWith(OutputCaptureExtension.class)
class LogSmsProviderTest {

    private static final String PHONE = "13800000000";
    private static final String CODE = "482913";

    @Test
    void codeIsMaskedByDefault(CapturedOutput output) {
        new LogSmsProvider(new IamProperties()).send(PHONE, CODE);

        String log = output.getAll();
        assertTrue(log.contains("[SMS-MOCK]") && log.contains(PHONE), log);
        assertFalse(log.contains(CODE), "日志里出现了明文验证码: " + log);
    }

    @Test
    void codeIsLoggedOnlyWhenEchoCodeIsOn(CapturedOutput output) {
        IamProperties props = new IamProperties();
        props.getSms().setEchoCode(true); // 仅限本地联调

        new LogSmsProvider(props).send(PHONE, CODE);

        assertTrue(output.getAll().contains(CODE));
    }
}
