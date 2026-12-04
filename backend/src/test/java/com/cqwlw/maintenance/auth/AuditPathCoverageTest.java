package com.cqwlw.maintenance.auth;

import com.cqwlw.maintenance.config.WebConfig;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 审计拦截器必须覆盖全部高敏感写操作路径，避免角色变更/系统设置等操作无留痕。 */
class AuditPathCoverageTest {

    /** 新增的高敏感路径必须全部在审计拦截器注册列表内。 */
    private static final List<String> REQUIRED = List.of(
            "/users/**", "/org/**", "/invites/**", "/grants/**",
            "/settings/**", "/regions/**", "/contracts/**", "/handovers/**",
            "/elevator-changes/**", "/export-approvals/**", "/projects/**", "/unit/accounts");

    @Test
    void auditInterceptorCoversAllSensitiveWritePaths() {
        Set<String> patterns = auditPatterns();
        for (String path : REQUIRED) {
            assertTrue(patterns.contains(path), "审计拦截器缺少路径 " + path + "；当前: " + patterns);
        }
    }

    /** 只取 AuditInterceptor 对应的那次注册（其他拦截器用 mock 不捕获）。 */
    private Set<String> auditPatterns() {
        InterceptorRegistry registry = mock(InterceptorRegistry.class);
        InterceptorRegistration registration = mock(InterceptorRegistration.class, RETURNS_SELF);
        when(registry.addInterceptor(any())).thenReturn(registration);
        new WebConfig(mock(AuthInterceptor.class), mock(PermissionInterceptor.class), mock(AdminRoleInterceptor.class),
                mock(AuditInterceptor.class), mock(LegacyModuleInterceptor.class))
                .addInterceptors(registry);

        ArgumentCaptor<String[]> captor = ArgumentCaptor.forClass(String[].class);
        verify(registration, atLeastOnce()).addPathPatterns(captor.capture());
        Set<String> patterns = new HashSet<>();
        for (String[] captured : captor.getAllValues()) {
            patterns.addAll(List.of(captured));
        }
        return patterns;
    }
}
