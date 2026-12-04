package com.cqwlw.maintenance.auth;

import com.cqwlw.maintenance.config.WebConfig;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 旧使用单位门户端点已下线：类不存在、鉴权排除列表不再放行这些路径。 */
class LegacyUnitEndpointsRemovedTest {

    private static final List<String> REMOVED = List.of(
            "/unit/login", "/unit/bind-wechat", "/unit/login-by-wechat",
            "/unit/accounts", "/unit/account/password");

    @Test
    void legacyControllerClassIsGone() {
        assertThrows(ClassNotFoundException.class,
                () -> Class.forName("com.cqwlw.maintenance.controller.UnitAccountController"));
        assertThrows(ClassNotFoundException.class,
                () -> Class.forName("com.cqwlw.maintenance.service.UnitAccountService"));
    }

    @Test
    void authInterceptorNoLongerExcludesLegacyPaths() {
        List<String> excludes = authExcludes();
        for (String path : REMOVED) {
            assertFalse(excludes.contains(path), "鉴权排除列表仍含已下线路径: " + path);
        }
    }

    private List<String> authExcludes() {
        InterceptorRegistry registry = mock(InterceptorRegistry.class);
        AuthInterceptor authInterceptor = mock(AuthInterceptor.class);
        InterceptorRegistration authRegistration = mock(InterceptorRegistration.class, RETURNS_SELF);
        InterceptorRegistration otherRegistration = mock(InterceptorRegistration.class, RETURNS_SELF);
        when(registry.addInterceptor(any())).thenReturn(otherRegistration);
        when(registry.addInterceptor(authInterceptor)).thenReturn(authRegistration);
        new WebConfig(authInterceptor, mock(PermissionInterceptor.class), mock(AdminRoleInterceptor.class),
                mock(AuditInterceptor.class), mock(LegacyModuleInterceptor.class))
                .addInterceptors(registry);
        ArgumentCaptor<String[]> captor = ArgumentCaptor.forClass(String[].class);
        verify(authRegistration, atLeastOnce()).excludePathPatterns(captor.capture());
        List<String> patterns = new ArrayList<>();
        for (String[] captured : captor.getAllValues()) {
            patterns.addAll(List.of(captured));
        }
        return patterns;
    }
}
