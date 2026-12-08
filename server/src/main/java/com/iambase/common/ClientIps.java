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

    /**
     * 客户端 IP。只有「最近一跳代理追加」的那一段可信：
     * X-Forwarded-For 是追加式的（nginx 的 $proxy_add_x_forwarded_for 会把客户端自带的值排在最前），
     * 取第一跳等于让调用方自己填 IP——登录日志 / 审计日志可被伪造，按 IP 的频控也会被绕过。
     * 因此依次取：X-Forwarded-For 的最后一个非空跳 → X-Real-IP → TCP 对端地址。
     * 这仍然以「后端只经代理可达」为前提：若后端端口可直接访问，任何请求头都是调用方说了算。
     */
    public static String from(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            String[] hops = forwarded.split(",");
            for (int i = hops.length - 1; i >= 0; i--) {
                if (!hops[i].isBlank()) {
                    return ipv4(hops[i].trim());
                }
            }
        }
        String realIp = request.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isBlank()) {
            return ipv4(realIp.trim());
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
