package com.cqwlw.maintenance.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/** 唯一权限执行点：只判定带 {@link RequirePerm} 的端点，方法级优先于类级。 */
@Component
public class PermissionInterceptor implements HandlerInterceptor {

    private final PermissionService permissionService;

    public PermissionInterceptor(PermissionService permissionService) {
        this.permissionService = permissionService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }
        RequirePerm annotation = method.getMethodAnnotation(RequirePerm.class);
        if (annotation == null) {
            annotation = method.getBeanType().getAnnotation(RequirePerm.class);
        }
        if (annotation == null) {
            return true;
        }
        boolean write = switch (annotation.access()) {
            case READ -> false;
            case WRITE -> true;
            case AUTO -> !"GET".equals(request.getMethod());
        };
        permissionService.require(MultiRoleGate.roles(request), annotation.value(), write);
        return true;
    }
}
