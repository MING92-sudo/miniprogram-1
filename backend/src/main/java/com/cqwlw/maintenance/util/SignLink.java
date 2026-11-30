package com.cqwlw.maintenance.util;

/** 使用单位 H5 签署链接：`{publicBaseUrl}/sign#/r/{recordId}?t={shareToken}`；token 在 hash 中，不进服务端日志。 */
public final class SignLink {

    private SignLink() {
    }

    public static String of(String publicBaseUrl, String recordId, String token) {
        if (recordId == null || recordId.isBlank() || token == null || token.isBlank()) {
            return "";
        }
        String path = "/sign#/r/" + recordId + "?t=" + token;
        String base = publicBaseUrl == null ? "" : publicBaseUrl.trim();
        if (base.isEmpty()) {
            return path;
        }
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + path;
    }
}
