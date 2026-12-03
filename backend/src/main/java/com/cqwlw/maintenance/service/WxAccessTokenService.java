package com.cqwlw.maintenance.service;

import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.config.AppProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.LinkedHashMap;
import java.util.Map;

import static com.cqwlw.maintenance.util.JsonUtil.MAPPER;

/** 微信稳定版 access_token：多实例共享，提前 5 分钟刷新；token 不落库、不写日志。 */
@Service
public class WxAccessTokenService {

    private static final Logger log = LoggerFactory.getLogger(WxAccessTokenService.class);
    private static final String STABLE_TOKEN_URL = "https://api.weixin.qq.com/cgi-bin/stable_token";
    private static final int EARLY_REFRESH_SECONDS = 300;

    private final AppProperties props;
    private final RestTemplate restTemplate;

    private volatile String accessToken;
    private volatile long expiresAtMillis;

    public WxAccessTokenService(AppProperties props,
                                @Qualifier("wxRestTemplate") RestTemplate restTemplate) {
        this.props = props;
        this.restTemplate = restTemplate;
    }

    /** 返回可用 token；过期或未获取时刷新。 */
    public String token() {
        String current = accessToken;
        if (current != null && System.currentTimeMillis() < expiresAtMillis) {
            return current;
        }
        synchronized (this) {
            if (accessToken != null && System.currentTimeMillis() < expiresAtMillis) {
                return accessToken;
            }
            return refresh();
        }
    }

    /** 微信返回 token 失效时由调用方清空缓存。 */
    public synchronized void invalidate() {
        accessToken = null;
        expiresAtMillis = 0L;
    }

    private String refresh() {
        if (!props.wxConfigured()) {
            throw new BizException(2001, "微信订阅消息未配置（WX_APPID / WX_APPSECRET）");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("grant_type", "client_credential");
        body.put("appid", props.getWxAppid());
        body.put("secret", props.getWxAppsecret());
        body.put("force_refresh", false);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        try {
            ResponseEntity<String> resp = restTemplate.postForEntity(
                    STABLE_TOKEN_URL, new HttpEntity<>(body, headers), String.class);
            Map<String, Object> data = MAPPER.readValue(String.valueOf(resp.getBody()),
                    new TypeReference<Map<String, Object>>() { });
            String token = data == null ? null : str(data.get("access_token"));
            if (token == null || token.isBlank()) {
                log.warn("stable_token 获取失败: errcode={}", data == null ? null : data.get("errcode"));
                throw new BizException(2001, "微信订阅消息 token 获取失败");
            }
            long expiresIn = longOf(data.get("expires_in"), 7200L);
            long ttl = Math.max(60L, expiresIn - EARLY_REFRESH_SECONDS);
            accessToken = token;
            expiresAtMillis = System.currentTimeMillis() + ttl * 1000L;
            log.debug("stable_token 已刷新");
            return token;
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            // 异常信息可能带请求 URL（含 secret），只记录类型。
            log.warn("stable_token 请求异常: {}", e.getClass().getSimpleName());
            throw new BizException(2001, "微信订阅消息 token 获取失败");
        }
    }

    private static String str(Object raw) {
        return raw == null ? null : String.valueOf(raw);
    }

    private static long longOf(Object raw, long def) {
        try {
            return raw == null ? def : Long.parseLong(String.valueOf(raw).trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
