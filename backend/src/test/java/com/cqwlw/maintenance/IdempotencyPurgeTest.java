package com.cqwlw.maintenance;

import com.cqwlw.maintenance.mapper.IdempotencyKeyMapper;
import com.cqwlw.maintenance.service.IdempotencyService;
import com.cqwlw.maintenance.util.TimeUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 幂等表定期清理：保留 7 天、批量循环、单批失败不中断；SQL 层已保证只删 response_json 非空行。 */
class IdempotencyPurgeTest {

    private IdempotencyKeyMapper mapper;
    private IdempotencyService service;

    @BeforeEach
    void setUp() {
        mapper = mock(IdempotencyKeyMapper.class);
        service = new IdempotencyService(mapper, TxTestSupport.noopTx());
    }

    @Test
    void purgeUsesSevenDayCutoffAndBatchesUntilEmpty() {
        // 第一批删满 5000 → 继续；第二批 2 行 → 停止
        when(mapper.purgeCompletedBefore(any(LocalDateTime.class), anyInt())).thenReturn(5000, 2);

        service.purgeExpired();

        verify(mapper, times(2)).purgeCompletedBefore(any(LocalDateTime.class), anyInt());
        ArgumentCaptor<LocalDateTime> cutoff = ArgumentCaptor.forClass(LocalDateTime.class);
        ArgumentCaptor<Integer> limit = ArgumentCaptor.forClass(Integer.class);
        verify(mapper, times(2)).purgeCompletedBefore(cutoff.capture(), limit.capture());
        // cutoff ≈ now - 7 天（允许测试运行秒级偏差）
        long days = java.time.temporal.ChronoUnit.DAYS.between(cutoff.getValue(), TimeUtil.now());
        assertTrue(days >= 6 && days <= 8, "保留期应为 7 天，实际间隔 " + days + " 天");
        assertEquals(5000, limit.getValue().intValue());
    }

    @Test
    void purgeDoesNothingWhenNoExpiredRows() {
        when(mapper.purgeCompletedBefore(any(LocalDateTime.class), anyInt())).thenReturn(0);
        service.purgeExpired();
        verify(mapper, times(1)).purgeCompletedBefore(any(LocalDateTime.class), anyInt());
    }

    @Test
    void purgeStopsOnBatchFailureWithoutPropagating() {
        // 第一批成功、第二批抛异常：定时任务不应把异常冒泡打断调度
        when(mapper.purgeCompletedBefore(any(LocalDateTime.class), anyInt()))
                .thenReturn(5000)
                .thenThrow(new RuntimeException("DB temporarily unavailable"));

        service.purgeExpired(); // 不应抛出
        verify(mapper, times(2)).purgeCompletedBefore(any(LocalDateTime.class), anyInt());
    }
}
