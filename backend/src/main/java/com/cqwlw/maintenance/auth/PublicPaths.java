package com.cqwlw.maintenance.auth;

import org.springframework.util.AntPathMatcher;

import java.util.List;

/** 无需登录的端点；WebConfig 的 excludePathPatterns 与安全网测试共用。 */
public final class PublicPaths {

    private static final AntPathMatcher MATCHER = new AntPathMatcher();

    private static final List<String> PATTERNS = List.of(
            "/health", "/health/ready",
            "/auth/login", "/auth/wx-login", "/auth/logout",
            "/auth/reset-password-by-wechat",
            "/unit/records/*/sign-view", "/unit/records/*/confirm-by-token",
            "/unit/records/*/refuse-by-token", "/unit/records/*/signature-upload",
            "/sign", "/sign/",
            "/", "/index.html", "/assets/**", "/favicon.ico", "/logo.png");

    private PublicPaths() {
    }

    public static String[] patterns() {
        return PATTERNS.toArray(String[]::new);
    }

    public static boolean isPublic(String path) {
        return PATTERNS.stream().anyMatch(pattern -> MATCHER.match(pattern, path));
    }
}
