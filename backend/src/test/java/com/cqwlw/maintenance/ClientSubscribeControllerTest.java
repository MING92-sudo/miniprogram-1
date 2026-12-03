package com.cqwlw.maintenance;

import com.cqwlw.maintenance.auth.AuthInterceptor;
import com.cqwlw.maintenance.common.ApiResponse;
import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.controller.ClientSubscribeController;
import com.cqwlw.maintenance.service.ClientSubscribeService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ClientSubscribeControllerTest {

    private final ClientSubscribeService service = mock(ClientSubscribeService.class);
    private final ClientSubscribeController controller = new ClientSubscribeController(service);

    @Test
    void settingUsesSessionAccount() {
        when(service.setting("ca_1")).thenReturn(Map.of("enabled", true, "remaining", 1));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(AuthInterceptor.ATTR_EMP_ID, "ca_1");

        ApiResponse<Map<String, Object>> response = controller.setting(request);

        assertEquals(0, response.getCode());
        assertEquals(true, response.getData().get("enabled"));
    }

    @Test
    void settingWithoutSessionRejected() {
        BizException e = assertThrows(BizException.class,
                () -> controller.setting(new MockHttpServletRequest()));
        assertEquals(401, e.getCode());
    }
}
