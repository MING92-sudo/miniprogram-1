package com.cqwlw.maintenance.service;

import com.cqwlw.maintenance.config.AppProperties;
import com.cqwlw.maintenance.mapper.OpLogMapper;
import com.cqwlw.maintenance.util.TimeUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/** 操作日志留存：按天清理过期行，分批删除避免长事务锁表。 */
@Service
public class OpLogRetentionService {

    private static final Logger log = LoggerFactory.getLogger(OpLogRetentionService.class);
    private static final int BATCH = 5000;

    private final OpLogMapper opLogMapper;
    private final AppProperties props;

    public OpLogRetentionService(OpLogMapper opLogMapper, AppProperties props) {
        this.opLogMapper = opLogMapper;
        this.props = props;
    }

    @Scheduled(cron = "0 20 3 * * ?", zone = "Asia/Shanghai")
    public int purgeExpired() {
        int days = Math.max(1, props.getOpLogRetentionDays());
        LocalDateTime cutoff = TimeUtil.now().minusDays(days);
        int total = 0;
        while (true) {
            int deleted;
            try {
                deleted = opLogMapper.deleteBefore(cutoff, BATCH);
            } catch (RuntimeException e) {
                log.warn("操作日志清理单批失败，停止本轮: {}", e.getMessage());
                break;
            }
            total += deleted;
            if (deleted < BATCH) {
                break;
            }
        }
        if (total > 0) {
            log.info("操作日志清理完成: 删除 {} 行（created_at < {}）", total, cutoff);
        }
        return total;
    }
}
