package com.iambase.common;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ClientIpsTest {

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
    void normalizesForwardedForFirstHopToo() {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getHeader("X-Forwarded-For"))
                .thenReturn("::ffff:203.0.113.7, 10.0.0.1");
        assertEquals("203.0.113.7", ClientIps.from(request));
    }

    @Test
    void normalizesRemoteAddrWhenNoProxyHeader() {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getHeader("X-Forwarded-For")).thenReturn(null);
        Mockito.when(request.getRemoteAddr()).thenReturn("0:0:0:0:0:0:0:1");
        assertEquals("127.0.0.1", ClientIps.from(request));
    }
}
