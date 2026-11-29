package com.cqwlw.maintenance.controller;

import com.cqwlw.maintenance.auth.AuthInterceptor;
import com.cqwlw.maintenance.mapper.SysUserRoleMapper;
import com.cqwlw.maintenance.service.IdempotencyService;
import com.cqwlw.maintenance.service.UnitPortalService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 客户报修必须进入幂等边界：同一 X-Idempotency-Key 只能建一单。 */
class UnitPortalReportFaultIdempotencyTest {

    private final UnitPortalService portal = mock(UnitPortalService.class);

    private UnitPortalController controller(IdempotencyService idem) {
        UnitPortalController c = new UnitPortalController(portal, mock(SysUserRoleMapper.class));
        c.setIdempotencyService(idem);
        return c;
    }

    private MockHttpServletRequest request() {
        MockHttpServletRequest r = new MockHttpServletRequest();
        r.setAttribute(AuthInterceptor.ATTR_UNIT_ID, "uu_1");
        return r;
    }

    /** 模拟 executeDb 的 reserve/replay 语义：同 key 第二次直接回放，不再执行 action。 */
    private IdempotencyService replayingIdem(Map<String, Object> cache) {
        IdempotencyService idem = mock(IdempotencyService.class);
        when(idem.executeDb(any(), any(), any(), any())).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            if (cache.containsKey(key)) {
                return cache.get(key);
            }
            Object result = ((Supplier<?>) inv.getArgument(3)).get();
            cache.put(key, result);
            return result;
        });
        return idem;
    }

    @Test
    void reportFaultRunsThroughIdempotencyBoundary() {
        IdempotencyService idem = mock(IdempotencyService.class);
        when(idem.executeDb(any(), any(), any(), any())).thenAnswer(inv ->
                ((Supplier<?>) inv.getArgument(3)).get());
        when(portal.reportFault(anyString(), any())).thenReturn(Map.of("id", "f1"));
        Map<String, Object> body = Map.of("elevatorCode", "EM-1");

        assertEquals("f1", controller(idem).reportFault(body, request(), "idem-report-1").getData().get("id"));
        verify(idem).executeDb(eq("idem-report-1"), any(), any(), any());
        verify(portal).reportFault("uu_1", body);
    }

    @Test
    void repeatedKeyReplaysWithoutCreatingSecondFault() {
        Map<String, Object> cache = new HashMap<>();
        when(portal.reportFault(anyString(), any())).thenReturn(Map.of("id", "f1"));
        Map<String, Object> body = Map.of("elevatorCode", "EM-1");
        UnitPortalController c = controller(replayingIdem(cache));

        c.reportFault(body, request(), "idem-report-1");
        c.reportFault(body, request(), "idem-report-1");

        verify(portal, times(1)).reportFault("uu_1", body);
        assertEquals(1, cache.size());
    }
}
