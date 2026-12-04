package com.iambase.modules.member.sms;

/**
 * 短信发送渠道。基座默认提供日志实现；
 * 接入真实短信商时在业务侧提供 @Primary 实现替换。
 */
public interface SmsProvider {

    void send(String phone, String code);
}
