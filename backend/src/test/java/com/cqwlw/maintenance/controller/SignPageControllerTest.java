package com.cqwlw.maintenance.controller;

import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SignPageControllerTest {

    @Test
    void servesH5PageWithNoReferrer() throws Exception {
        ResponseEntity<byte[]> res = new SignPageController().page();
        assertEquals(200, res.getStatusCode().value());
        assertEquals("no-referrer", res.getHeaders().getFirst("Referrer-Policy"));
        String html = new String(res.getBody(), StandardCharsets.UTF_8);
        assertTrue(html.contains("电子签名确认"), "H5 签署页内容缺失");
        assertTrue(html.contains("X-Share-Token"), "H5 未接 token 链");
    }
}
