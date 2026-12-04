package com.iambase.modules.member.sms;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class LogSmsProvider implements SmsProvider {

    @Override
    public void send(String phone, String code) {
        log.info("[SMS-MOCK] 向 {} 发送验证码 {}", phone, code);
    }
}
