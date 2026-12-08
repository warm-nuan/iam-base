package com.iambase.common;

/**
 * 业务错误码约定（HTTP 200 + R.code）。
 * 0 成功；400 一般业务失败；401 未认证；403 无权限；429 频率限制；5xx 系统异常。
 */
public final class ApiCodes {

    /** 需要先完成图形验证码（登录失败达到阈值 / 短信发送前） */
    public static final int CAPTCHA_REQUIRED = 4001;

    /** 图形验证码未通过或已过期 */
    public static final int CAPTCHA_INVALID = 4002;

    /** 登录失败次数过多，账号临时锁定 */
    public static final int ACCOUNT_LOCKED = 423;

    /** 管理员密码由他人发放且尚未修改：除改密流程外，其余管理端接口拒绝访问（见 @PasswordChangeExempt） */
    public static final int PASSWORD_CHANGE_REQUIRED = 4003;

    /** 来源 IP 在窗口内登录失败过多：请求直接拒绝，不计数、不写登录日志（见 LoginGuardService） */
    public static final int IP_THROTTLED = 429;

    private ApiCodes() {}
}
