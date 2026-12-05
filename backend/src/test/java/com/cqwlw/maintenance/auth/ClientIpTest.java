package com.cqwlw.maintenance.auth;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 限流按真实客户端 IP 分桶：云托管网关后 remoteAddr 是网关 IP，需采信 X-Forwarded-For 第一段。 */
class ClientIpTest {

    @Test
    void usesFirstForwardedHop() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRemoteAddr("10.0.0.1");
        req.addHeader("X-Forwarded-For", "203.0.113.9, 10.0.0.1");
        assertEquals("203.0.113.9", ClientIp.of(req));
    }

    @Test
    void fallsBackToRemoteAddrWhenNoForwardedHeader() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRemoteAddr("10.0.0.1");
        assertEquals("10.0.0.1", ClientIp.of(req));
    }

    @Test
    void ignoresBlankForwardedHeader() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRemoteAddr("10.0.0.1");
        req.addHeader("X-Forwarded-For", "   ");
        assertEquals("10.0.0.1", ClientIp.of(req));
    }

    @Test
    void untrustedModeIgnoresForwardedHeader() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRemoteAddr("10.0.0.1");
        req.addHeader("X-Forwarded-For", "203.0.113.9");
        assertEquals("10.0.0.1", ClientIp.of(req, false));
    }
}
