package com.iambase.common;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

public final class ClientIps {

    public static String current() {
        ServletRequestAttributes attrs =
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        return attrs == null ? "" : from(attrs.getRequest());
    }

    public static String from(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return ipv4(forwarded.split(",")[0].trim());
        }
        return ipv4(request.getRemoteAddr());
    }

    /**
     * IPv6 里「其实是 IPv4」的两种形式归一化为点分 IPv4：
     *   ::1 / 0:0:0:0:0:0:0:1（IPv6 回环）           → 127.0.0.1
     *   ::ffff:192.0.2.1（IPv4-mapped，常见于代理）  → 192.0.2.1
     * 真正走 IPv6 的客户端没有对应的 IPv4 可取，原样保留。
     */
    static String ipv4(String ip) {
        if (ip == null || ip.isEmpty()) {
            return ip;
        }
        // 某些代理会给 IPv6 加方括号
        String v = ip.startsWith("[") && ip.endsWith("]")
                ? ip.substring(1, ip.length() - 1) : ip;
        if ("::1".equals(v) || "0:0:0:0:0:0:0:1".equals(v)) {
            return "127.0.0.1";
        }
        if (v.startsWith("::ffff:")) {
            String mapped = v.substring(7);
            if (mapped.chars().filter(c -> c == '.').count() == 3) {
                return mapped;
            }
        }
        return ip;
    }

    private ClientIps() {}
}
