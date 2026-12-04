package com.cqwlw.maintenance.auth;

import com.cqwlw.maintenance.config.WebConfig;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 就绪探针供云托管/监控匿名访问，不能被登录拦截器挡住。 */
class HealthReadyAuthExemptionTest {

    @Test
    void readyEndpointIsExcludedFromAuth() {
        InterceptorRegistry registry = mock(InterceptorRegistry.class);
        InterceptorRegistration registration = mock(InterceptorRegistration.class, RETURNS_SELF);
        when(registry.addInterceptor(any())).thenReturn(registration);
        new WebConfig(mock(AuthInterceptor.class), mock(PermissionInterceptor.class), mock(AdminRoleInterceptor.class),
                mock(AuditInterceptor.class), mock(LegacyModuleInterceptor.class))
                .addInterceptors(registry);

        ArgumentCaptor<String[]> captor = ArgumentCaptor.forClass(String[].class);
        verify(registration).excludePathPatterns(captor.capture());

        assertTrue(List.of(captor.getValue()).contains("/health/ready"),
                "auth 排除列表应包含 /health/ready，实际: " + List.of(captor.getValue()));
    }
}
