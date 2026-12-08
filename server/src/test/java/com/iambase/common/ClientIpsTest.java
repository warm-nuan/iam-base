package com.iambase.common;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 客户端 IP 的取法：X-Forwarded-For 是追加式的，客户端自带的那段排在最前，
 * 只有「最近一跳代理追加」的最后一段可信。依次取 XFF 最后一个非空跳 → X-Real-IP → TCP 对端。
 */
class ClientIpsTest {

    private static HttpServletRequest request(String forwardedFor, String realIp, String remoteAddr) {
        return new MockHttpServletRequest("GET", "/") {
            @Override
            public String getHeader(String name) {
                return switch (name) {
                    case "X-Forwarded-For" -> forwardedFor;
                    case "X-Real-IP" -> realIp;
                    default -> super.getHeader(name);
                };
            }

            @Override
            public String getRemoteAddr() {
                return remoteAddr;
            }
        };
    }

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    // ────────────────────────── IPv6 归一化 ──────────────────────────

    @Test
    void normalizesIpv6LoopbackToIpv4() {
        assertEquals("127.0.0.1", ClientIps.ipv4("0:0:0:0:0:0:0:1"));
        assertEquals("127.0.0.1", ClientIps.ipv4("::1"));
        assertEquals("127.0.0.1", ClientIps.ipv4("[::1]"));
    }

    @Test
    void unwrapsIpv4MappedForm() {
        assertEquals("192.168.1.5", ClientIps.ipv4("::ffff:192.168.1.5"));
        assertEquals("10.0.0.1", ClientIps.ipv4("[::ffff:10.0.0.1]"));
    }

    @Test
    void keepsPlainIpv4AndRealIpv6AsIs() {
        assertEquals("192.168.1.5", ClientIps.ipv4("192.168.1.5"));
        assertEquals("2001:db8::1", ClientIps.ipv4("2001:db8::1"));
        assertNull(ClientIps.ipv4(null));
        assertEquals("", ClientIps.ipv4(""));
    }

    @Test
    void mappedFormThatIsNotDottedIpv4IsLeftAlone() {
        // ::ffff:7f00:1 是十六进制写法的 IPv4 映射，没有点分 IPv4 可取：原样保留，不能截出错值
        assertEquals("::ffff:7f00:1", ClientIps.ipv4("::ffff:7f00:1"));
    }

    // ────────────────────────── 取值优先级 ──────────────────────────

    @Test
    void takesTheLastForwardedHopNotTheFirst() {
        // "客户端自带的值" 排在最前：取第一跳等于让调用方自己填 IP（登录日志 / 审计可伪造，按 IP 的频控可绕过）
        assertEquals("10.0.0.1", ClientIps.from(request("203.0.113.7, 10.0.0.1", null, "192.0.2.10")));
        assertEquals("203.0.113.7", ClientIps.from(request("1.2.3.4, 203.0.113.7", null, "192.0.2.10")));
        assertEquals("198.51.100.4",
                ClientIps.from(request("9.9.9.9, 203.0.113.7, 198.51.100.4", null, "192.0.2.10")));
    }

    @Test
    void forwardedForWinsOverRealIpAndRemoteAddr() {
        // 只做追加的负载均衡会把客户端伪造的 X-Real-IP 原样透传，所以 XFF 在前
        assertEquals("203.0.113.7", ClientIps.from(request("203.0.113.7", "6.6.6.6", "192.0.2.10")));
    }

    @Test
    void blankTrailingHopsAreSkipped() {
        assertEquals("203.0.113.7", ClientIps.from(request("203.0.113.7, ", null, "192.0.2.10")));
        assertEquals("203.0.113.7", ClientIps.from(request("203.0.113.7, ,  ", null, "192.0.2.10")));
    }

    @Test
    void aForwardedForMadeOnlyOfBlanksFallsThrough() {
        assertEquals("6.6.6.6", ClientIps.from(request(" , ", "6.6.6.6", "192.0.2.10")));
        assertEquals("192.0.2.10", ClientIps.from(request(" , ", "  ", "192.0.2.10")));
    }

    @Test
    void fallsBackToRealIpThenToThePeerAddress() {
        assertEquals("6.6.6.6", ClientIps.from(request(null, "6.6.6.6", "192.0.2.10")));
        assertEquals("6.6.6.6", ClientIps.from(request("", " 6.6.6.6 ", "192.0.2.10")));
        assertEquals("192.0.2.10", ClientIps.from(request(null, " ", "192.0.2.10")));
    }

    @Test
    void normalizationAppliesToEverySource() {
        assertEquals("127.0.0.1", ClientIps.from(request("::1", null, "192.0.2.10")));
        assertEquals("203.0.113.7", ClientIps.from(request("::ffff:203.0.113.7", null, "192.0.2.10")));
        assertEquals("203.0.113.7", ClientIps.from(request(null, "[::ffff:203.0.113.7]", "192.0.2.10")));
        assertEquals("127.0.0.1", ClientIps.from(request(null, null, "0:0:0:0:0:0:0:1")));
    }

    // ────────────────────────── 当前请求 ──────────────────────────

    @Test
    void currentIsEmptyOutsideAWebRequestAndThePeerAddressInside() {
        assertEquals("", ClientIps.current());

        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(
                new MockHttpServletRequest("GET", "/") {
                    @Override
                    public String getRemoteAddr() {
                        return "198.51.100.7";
                    }
                }));
        assertEquals("198.51.100.7", ClientIps.current());
    }
}
