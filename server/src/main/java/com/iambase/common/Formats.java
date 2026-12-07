package com.iambase.common;

/**
 * 管理域联系字段的格式约定（正则供 @Pattern 引用，前端同构镜像）。
 * 手机号两段式：不带 + 视为中国大陆手机号（1[3-9] 开头 11 位，贴合国内主要场景，
 * 纯数字乱填直接拒绝）；国际号码必须显式携带 + 国家码（+ 后 7-15 位，E.164 范围，
 * 兼容各国长短）。统一允许空串 = 未填写。
 * 注意：会员域的手机号是登录标识（绑短信下发），仍用中国大陆手机号规则，
 * 国际化会员体系由业务方 fork 后自行替换。
 */
public final class Formats {

    /** 联系用手机号（非登录标识）：大陆 11 位，或 + 国家码国际格式 */
    public static final String PHONE = "^$|^1[3-9]\\d{9}$|^\\+[1-9]\\d{6,14}$";

    /** 邮箱：local@domain.tld，不含空白 */
    public static final String EMAIL = "^$|^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$";

    private Formats() {}
}
