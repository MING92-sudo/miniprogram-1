package com.cqwlw.maintenance.controller;

import org.springframework.core.io.ClassPathResource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** 使用单位 H5 签署页：匿名访问，recordId/token 只在 URL hash 中（服务端日志与 Referer 均不可见）。 */
@RestController
public class SignPageController {

    @GetMapping({"/sign", "/sign/"})
    public ResponseEntity<byte[]> page() throws IOException {
        byte[] body = new ClassPathResource("h5/sign.html").getInputStream().readAllBytes();
        return ResponseEntity.ok()
                .contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
                .cacheControl(CacheControl.noCache())
                .header("Referrer-Policy", "no-referrer")
                .header("X-Frame-Options", "DENY")
                .header("X-Content-Type-Options", "nosniff")
                .body(body);
    }
}
