package com.cqwlw.maintenance.service;

import com.cqwlw.maintenance.config.AppProperties;
import com.cqwlw.maintenance.mapper.OpLogMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OpLogRetentionServiceTest {

    @Test
    void deletesInBatchesUntilDrained() {
        OpLogMapper mapper = mock(OpLogMapper.class);
        when(mapper.deleteBefore(any(), anyInt())).thenReturn(5000, 5000, 12);
        OpLogRetentionService service = new OpLogRetentionService(mapper, new AppProperties());

        assertEquals(10012, service.purgeExpired());
        verify(mapper, times(3)).deleteBefore(any(), anyInt());
    }

    @Test
    void stopsWhenBatchDeleteFails() {
        OpLogMapper mapper = mock(OpLogMapper.class);
        when(mapper.deleteBefore(any(), anyInt())).thenThrow(new IllegalStateException("db down"));
        OpLogRetentionService service = new OpLogRetentionService(mapper, new AppProperties());

        assertEquals(0, service.purgeExpired());
        verify(mapper).deleteBefore(any(), anyInt());
    }
}
