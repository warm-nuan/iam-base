package com.iambase.common;

import lombok.Getter;

/**
 * 业务异常：code 走 R.code，message 为中文兜底文案。
 *
 * 国际化约定：携带 msgKey 时由 Messages 在写响应时按请求语言
 * （Accept-Language）解析为 messages[_en].properties 中的词条，
 * 未携带或词条缺失时原样输出 message —— 服务代码始终可读中文。
 */
@Getter
public class BizException extends RuntimeException {

    private final int code;

    /** 可选：消息词条 key（classpath:messages*.properties） */
    private final String msgKey;

    /** 可选：词条插值参数（MessageFormat 位置参数 {0} {1} …） */
    private final Object[] args;

    public BizException(String message) {
        this(400, message, null);
    }

    public BizException(int code, String message) {
        this(code, message, null);
    }

    /** 业务失败（code 400）+ 词条 key */
    public BizException(String message, String msgKey, Object... args) {
        this(400, message, msgKey, args);
    }

    public BizException(int code, String message, String msgKey, Object... args) {
        super(message);
        this.code = code;
        this.msgKey = msgKey;
        this.args = args;
    }
}
