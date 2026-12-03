package com.cqwlw.maintenance.controller;

import com.cqwlw.maintenance.auth.AuthInterceptor;
import com.cqwlw.maintenance.common.ApiResponse;
import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.service.ClientSubscribeService;
import com.cqwlw.maintenance.service.IdempotencyService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.function.Supplier;

@RestController
public class ClientSubscribeController {

    private final ClientSubscribeService subscribeService;
    private IdempotencyService idempotencyService;

    @Autowired(required = false)
    public void setIdempotencyService(IdempotencyService idempotencyService) {
        this.idempotencyService = idempotencyService;
    }

    public ClientSubscribeController(ClientSubscribeService subscribeService) {
        this.subscribeService = subscribeService;
    }

    @GetMapping("/unit/subscribe-setting")
    public ApiResponse<Map<String, Object>> setting(HttpServletRequest request) {
        return ApiResponse.ok(subscribeService.setting(accountId(request)));
    }

    @PostMapping("/unit/subscribe-authorization")
    public ApiResponse<Map<String, Object>> authorize(
            @RequestBody(required = false) Map<String, Object> body,
            @RequestHeader(value = "X-Idempotency-Key", required = false) String idemKey,
            HttpServletRequest request) {
        String result = body == null || body.get("result") == null ? "" : String.valueOf(body.get("result"));
        return withIdempotency(idemKey, body, request,
                () -> subscribeService.authorize(accountId(request), result));
    }

    private ApiResponse<Map<String, Object>> withIdempotency(String key, Object body, HttpServletRequest request,
                                                             Supplier<Map<String, Object>> action) {
        if (idempotencyService == null) {
            return ApiResponse.ok(action.get());
        }
        return ApiResponse.ok(idempotencyService.executeDb(key, body, request, action));
    }

    private static String accountId(HttpServletRequest request) {
        Object id = request.getAttribute(AuthInterceptor.ATTR_EMP_ID);
        if (id == null) {
            throw new BizException(401, "请先登录");
        }
        return String.valueOf(id);
    }
}
