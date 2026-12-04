package com.cqwlw.maintenance.auth;

import com.cqwlw.maintenance.config.WebConfig;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.config.annotation.InterceptorRegistration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WebConfigOrderTest {

    /** AuthInterceptor 必须先于 PermissionInterceptor，否则 roles 为空导致全量 403。 */
    @Test
    void authInterceptorRegisteredBeforePermissionInterceptor() {
        InterceptorRegistry registry = mock(InterceptorRegistry.class);
        InterceptorRegistration registration = mock(InterceptorRegistration.class, RETURNS_SELF);
        when(registry.addInterceptor(any())).thenReturn(registration);

        AuthInterceptor auth = mock(AuthInterceptor.class);
        PermissionInterceptor permission = mock(PermissionInterceptor.class);
        new WebConfig(auth, permission, mock(AuditInterceptor.class), mock(LegacyModuleInterceptor.class))
                .addInterceptors(registry);

        var order = inOrder(registry);
        order.verify(registry).addInterceptor(auth);
        order.verify(registry).addInterceptor(permission);
    }
}
