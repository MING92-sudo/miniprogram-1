package com.cqwlw.maintenance.controller;

import com.cqwlw.maintenance.auth.PermissionInterceptor;
import com.cqwlw.maintenance.auth.StaticPermissionService;
import com.cqwlw.maintenance.common.BizException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.method.HandlerMethod;

import static org.junit.jupiter.api.Assertions.assertThrows;

/** 测试辅助：先走真实 PermissionInterceptor，再断言控制器行为。 */
final class PermissionProbe {

    private static final PermissionInterceptor INTERCEPTOR =
            new PermissionInterceptor(new StaticPermissionService());

    private PermissionProbe() {
    }

    static void allow(Object controller, String method, MockHttpServletRequest request, Class<?>... params) {
        try {
            INTERCEPTOR.preHandle(request, null, handler(controller, method, params));
        } catch (Exception e) {
            throw new AssertionError("expected allowed: " + method, e);
        }
    }

    static BizException deny(Object controller, String method, MockHttpServletRequest request, Class<?>... params) {
        return assertThrows(BizException.class,
                () -> INTERCEPTOR.preHandle(request, null, handler(controller, method, params)));
    }

    private static HandlerMethod handler(Object controller, String method, Class<?>... params) {
        try {
            return new HandlerMethod(controller, controller.getClass().getDeclaredMethod(method, params));
        } catch (NoSuchMethodException e) {
            throw new AssertionError(e);
        }
    }
}
