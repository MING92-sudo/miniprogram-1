package com.cqwlw.maintenance.controller;

import com.cqwlw.maintenance.auth.AuthInterceptor;
import com.cqwlw.maintenance.common.ApiResponse;
import com.cqwlw.maintenance.entity.HandoverOrder;
import com.cqwlw.maintenance.service.HandoverService;
import com.cqwlw.maintenance.service.IdempotencyService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 发起移交必须进入幂等边界：同一 X-Idempotency-Key 只能建一单。 */
class HandoverInitIdempotencyTest {

    private MockHttpServletRequest request() {
        MockHttpServletRequest r = new MockHttpServletRequest();
        r.setAttribute(AuthInterceptor.ATTR_ROLES, Set.of("INST_PM"));
        return r;
    }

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
    void initForwardsIdempotencyKey() {
        HandoverService svc = mock(HandoverService.class);
        when(svc.init(any(), any())).thenReturn(new HandoverOrder());
        IdempotencyService idem = mock(IdempotencyService.class);
        when(idem.executeDb(any(), any(), any(), any())).thenAnswer(inv ->
                ((Supplier<?>) inv.getArgument(3)).get());
        HandoverController c = new HandoverController(svc);
        c.setIdempotencyService(idem);
        Map<String, Object> body = Map.of("projectName", "演示项目");

        assertNotNull(c.init(body, request(), "idem-handover-1").getData());
        verify(idem).executeDb(eq("idem-handover-1"), eq(body), any(), any());
        verify(svc).init(eq(body), any());
    }

    @Test
    void repeatedKeyReplaysWithoutCreatingSecondHandover() {
        HandoverService svc = mock(HandoverService.class);
        when(svc.init(any(), any())).thenReturn(new HandoverOrder());
        Map<String, Object> cache = new HashMap<>();
        HandoverController c = new HandoverController(svc);
        c.setIdempotencyService(replayingIdem(cache));
        Map<String, Object> body = Map.of("projectName", "演示项目");

        c.init(body, request(), "idem-handover-1");
        c.init(body, request(), "idem-handover-1");

        verify(svc, times(1)).init(eq(body), any());
        assertEquals(1, cache.size());
    }

    @Test
    void replayPreservesEntityFieldsThroughMapRoundTrip() {
        HandoverOrder seeded = new HandoverOrder();
        seeded.id = "h_roundtrip";
        seeded.projectName = "保真测试";
        seeded.createdAt = LocalDateTime.of(2026, 11, 29, 10, 30, 0);
        seeded.ratedSpeed = new BigDecimal("1.75");
        HandoverService svc = mock(HandoverService.class);
        when(svc.init(any(), any())).thenReturn(seeded);
        Map<String, Object> cache = new HashMap<>();
        HandoverController c = new HandoverController(svc);
        c.setIdempotencyService(replayingIdem(cache));
        Map<String, Object> body = Map.of("projectName", "保真测试");

        c.init(body, request(), "idem-rt");
        ApiResponse<HandoverOrder> replayed = c.init(body, request(), "idem-rt");
        HandoverOrder got = replayed.getData();

        assertNotNull(got);
        assertEquals("h_roundtrip", got.id);
        assertEquals("保真测试", got.projectName);
        assertEquals(seeded.createdAt, got.createdAt);
        assertEquals(0, seeded.ratedSpeed.compareTo(got.ratedSpeed));
    }

    @Test
    void initStillCreatesWhenIdempotencyServiceAbsent() {
        HandoverService svc = mock(HandoverService.class);
        when(svc.init(any(), any())).thenReturn(new HandoverOrder());

        assertNotNull(new HandoverController(svc)
                .init(Map.of("projectName", "演示项目"), request(), null).getData());
        verify(svc).init(any(), any());
    }
}
