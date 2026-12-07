package com.iambase.common;

import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Component;

/**
 * 业务消息本地化：BizException 带 msgKey 时按请求语言解析词条，
 * 词条缺失回退异常里的中文兜底文案。解析统一放在写响应处
 * （GlobalExceptionHandler / AuthInterceptor），业务服务不感知语言。
 */
@Component
public class Messages {

    private final MessageSource messageSource;

    public Messages(MessageSource messageSource) {
        this.messageSource = messageSource;
    }

    /** 解析业务异常：带 key 走词条，否则原样输出中文 message */
    public String resolve(BizException e) {
        if (e.getMsgKey() == null) {
            return e.getMessage();
        }
        return messageSource.getMessage(e.getMsgKey(), e.getArgs(), e.getMessage(),
                LocaleContextHolder.getLocale());
    }
}
