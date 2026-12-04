package com.cqwlw.maintenance.auth;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.method.HandlerMethod;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class PermissionInterceptorTest {

    private final PermissionService service = mock(PermissionService.class);
    private final PermissionInterceptor interceptor = new PermissionInterceptor(service);

    static class SampleController {
        @RequirePerm("elevator:view")
        void annotated() {
        }

        void plain() {
        }

        @RequirePerm(value = "elevator:view", access = RequirePerm.Access.READ)
        void readAnnotated() {
        }
    }

    @RequirePerm(value = "elevator:view", access = RequirePerm.Access.READ)
    static class ClassAnnotatedController {
        @RequirePerm(value = "elevator:edit", access = RequirePerm.Access.WRITE)
        void method() {
        }

        void inherited() {
        }
    }

    private static HandlerMethod handler(Object bean, String name) throws NoSuchMethodException {
        return new HandlerMethod(bean, bean.getClass().getDeclaredMethod(name));
    }

    private static MockHttpServletRequest request(String method) {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setMethod(method);
        req.setAttribute(AuthInterceptor.ATTR_ROLES, Set.of("PLATFORM_ADMIN"));
        return req;
    }

    @Test
    void annotationInvokesService() throws Exception {
        assertTrue(interceptor.preHandle(request("GET"), null, handler(new SampleController(), "annotated")));
        verify(service).require(Set.of("PLATFORM_ADMIN"), "elevator:view", false);
    }

    @Test
    void noAnnotationPassesThrough() throws Exception {
        assertTrue(interceptor.preHandle(request("POST"), null, handler(new SampleController(), "plain")));
        verifyNoInteractions(service);
    }

    @Test
    void methodAnnotationOverridesClass() throws Exception {
        assertTrue(interceptor.preHandle(request("GET"), null, handler(new ClassAnnotatedController(), "method")));
        verify(service).require(Set.of("PLATFORM_ADMIN"), "elevator:edit", true);
    }

    @Test
    void classAnnotationAppliesToUnannotatedMethod() throws Exception {
        assertTrue(interceptor.preHandle(request("GET"), null, handler(new ClassAnnotatedController(), "inherited")));
        verify(service).require(Set.of("PLATFORM_ADMIN"), "elevator:view", false);
    }

    @Test
    void autoModeUsesHttpMethod() throws Exception {
        assertTrue(interceptor.preHandle(request("POST"), null, handler(new SampleController(), "annotated")));
        verify(service).require(Set.of("PLATFORM_ADMIN"), "elevator:view", true);
    }

    @Test
    void explicitReadOnPost() throws Exception {
        assertTrue(interceptor.preHandle(request("POST"), null, handler(new SampleController(), "readAnnotated")));
        verify(service).require(Set.of("PLATFORM_ADMIN"), "elevator:view", false);
    }
}
