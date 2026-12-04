package com.iambase.common;

/**
 * 统一响应包装。code = 0 成功；401 未认证；403 无权限；4xx 业务失败；500 系统异常。
 */
public record R<T>(int code, String msg, T data) {

    public static <T> R<T> ok(T data) {
        return new R<>(0, "ok", data);
    }

    public static R<Void> ok() {
        return new R<>(0, "ok", null);
    }

    public static <T> R<T> fail(int code, String msg) {
        return new R<>(code, msg, null);
    }
}
