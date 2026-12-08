package com.iambase.modules.member.sms;

import com.iambase.config.IamProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 短信通道的占位实现：不发短信，只写日志。接入真实通道时实现 {@link SmsProvider} 替换。
 *
 * 验证码是等效于一次性密码的凭据：日志的读者面远大于密钥的读者面，默认只记录脱敏值。
 * 仅当 iam.sms.echo-code=true（仅限本地联调）时才把明文写进日志——该开关的含义就是
 * 「此环境里验证码不作为机密」。
 */
@Slf4j
@Component
public class LogSmsProvider implements SmsProvider {

    private final IamProperties props;

    public LogSmsProvider(IamProperties props) {
        this.props = props;
    }

    @Override
    public void send(String phone, String code) {
        if (props.getSms().isEchoCode()) {
            log.info("[SMS-MOCK] 向 {} 发送验证码 {}", phone, code);
        } else {
            log.info("[SMS-MOCK] 向 {} 发送验证码 ****（未接入短信通道；本地联调请用 dev profile 回显验证码）", phone);
        }
    }
}
