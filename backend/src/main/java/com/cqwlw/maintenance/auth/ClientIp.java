package com.cqwlw.maintenance.auth;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 取真实客户端 IP 用于限流分桶。
 * 云托管网关后 getRemoteAddr() 是网关 IP，网关注入的 X-Forwarded-For 第一段才是客户端 IP。
 * 安全前提：服务只能经网关访问、容器不直接暴露公网——否则攻击者可伪造该头绕过限流。
 * 仅用于限流分桶，不用于改 getServerName()/URL 拼装，避免放大 Host 投毒风险。
 */
public final class ClientIp {

    private ClientIp() {
    }

    /** 兼容旧调用：调用方已确认处于可信反代边界时使用。 */
    public static String of(HttpServletRequest request) {
        return of(request, true);
    }

    /** trustForwarded=false 时忽略客户端可伪造的 X-Forwarded-For，回退 TCP 源地址。 */
    public static String of(HttpServletRequest request, boolean trustForwarded) {
        if (trustForwarded) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                String first = forwarded.split(",", 2)[0].trim();
                if (!first.isEmpty()) {
                    return first;
                }
            }
        }
        return request.getRemoteAddr();
    }
}
