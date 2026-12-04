package com.iambase.security;

import java.util.Set;

/**
 * 当前请求的认证信息（由 AuthInterceptor 写入，Controller/Service 中读取）。
 */
public final class AuthContext {

    public record Principal(Long userId, String username, Domain domain, Set<String> perms) {}

    private static final ThreadLocal<Principal> HOLDER = new ThreadLocal<>();

    public static void set(Principal principal) {
        HOLDER.set(principal);
    }

    public static Principal get() {
        return HOLDER.get();
    }

    public static void clear() {
        HOLDER.remove();
    }

    private AuthContext() {}
}
