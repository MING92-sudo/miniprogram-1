package com.cqwlw.maintenance.service;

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

/** 微信订阅消息发送；只做 token 失效重试，业务失败不自动重发。 */
@Service
public class WxSubscribeMessageClient {

    private static final Logger log = LoggerFactory.getLogger(WxSubscribeMessageClient.class);
    private static final String SEND_URL = "https://api.weixin.qq.com/cgi-bin/message/subscribe/send";

    public record SendResult(String status, String errorMessage) {
        public boolean sent() {
            return "SENT".equals(status);
        }

        public boolean invalidGrant() {
            return "INVALID".equals(status);
        }
    }

    private final AppProperties props;
    private final WxAccessTokenService tokenService;
    private final RestTemplate restTemplate;

    public WxSubscribeMessageClient(AppProperties props, WxAccessTokenService tokenService,
                                    @Qualifier("wxRestTemplate") RestTemplate restTemplate) {
        this.props = props;
        this.tokenService = tokenService;
        this.restTemplate = restTemplate;
    }

    /**
     * 发送一条订阅消息。
     *
     * @param openid 客户账号绑定的微信 openid
     * @param fields 模板字段名到值的映射，字段名须与模板一致
     */
    public SendResult send(String openid, Map<String, String> fields) {
        if (!props.wxSubscribeConfigured()) {
            return new SendResult("SKIPPED", "订阅消息未配置");
        }
        if (openid == null || openid.isBlank()) {
            return new SendResult("SKIPPED", "账号未绑定微信");
        }
        Map<String, Object> payload = payload(openid, fields);
        SendResult result = doSend(payload);
        if ("TOKEN_INVALID".equals(result.status())) {
            tokenService.invalidate();
            result = doSend(payload);
        }
        return result;
    }

    private Map<String, Object> payload(String openid, Map<String, String> fields) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("touser", openid);
        body.put("template_id", props.getWxSubscribeBillingTemplateId());
        body.put("page", props.getWxSubscribeBillingPage());
        body.put("miniprogram_state", props.getWxSubscribeMiniprogramState());
        Map<String, Object> data = new LinkedHashMap<>();
        if (fields != null) {
            fields.forEach((k, v) -> data.put(k, Map.of("value", v == null ? "" : v)));
        }
        body.put("data", data);
        return body;
    }

    private SendResult doSend(Map<String, Object> payload) {
        String url = SEND_URL + "?access_token=" + tokenService.token();
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        try {
            ResponseEntity<String> resp = restTemplate.postForEntity(
                    url, new HttpEntity<>(payload, headers), String.class);
            return parse(String.valueOf(resp.getBody()));
        } catch (Exception e) {
            // 异常信息可能带 access_token，只记录类型。
            log.warn("订阅消息发送异常: {}", e.getClass().getSimpleName());
            return new SendResult("FAILED", "发送异常");
        }
    }

    private SendResult parse(String raw) {
        try {
            Map<String, Object> data = MAPPER.readValue(raw, new TypeReference<Map<String, Object>>() { });
            int errcode = intOf(data == null ? null : data.get("errcode"));
            if (errcode == 0) {
                return new SendResult("SENT", null);
            }
            String errmsg = data == null || data.get("errmsg") == null ? "" : String.valueOf(data.get("errmsg"));
            if (errcode == 43101) {
                return new SendResult("INVALID", "43101 " + errmsg);
            }
            if (errcode == 40001 || errcode == 42001) {
                return new SendResult("TOKEN_INVALID", "errcode=" + errcode);
            }
            log.warn("订阅消息发送失败: errcode={}", errcode);
            return new SendResult("FAILED", "errcode=" + errcode + " " + errmsg);
        } catch (Exception e) {
            return new SendResult("FAILED", "响应解析失败");
        }
    }

    private static int intOf(Object raw) {
        try {
            return raw == null ? -1 : Integer.parseInt(String.valueOf(raw).trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
