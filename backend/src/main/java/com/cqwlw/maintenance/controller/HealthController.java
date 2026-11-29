package com.cqwlw.maintenance.controller;

import com.cqwlw.maintenance.common.ApiResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.sql.PreparedStatement;
import java.util.Map;

@RestController
public class HealthController {

    private static final Logger log = LoggerFactory.getLogger(HealthController.class);

    private final JdbcTemplate jdbcTemplate;

    public HealthController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping("/health")
    public ApiResponse<Map<String, Object>> health() {
        return ApiResponse.ok(Map.of("status", "UP"));
    }

    /** 就绪探针：DB 不可达时返回真实 503，但只接告警不接探活，避免抖动触发全量缩容。 */
    @GetMapping("/health/ready")
    public ResponseEntity<ApiResponse<Map<String, Object>>> ready() {
        try {
            PreparedStatementCreator psc = con -> {
                PreparedStatement ps = con.prepareStatement("SELECT 1");
                ps.setQueryTimeout(2);
                return ps;
            };
            Integer result = jdbcTemplate.query(psc, rs -> rs.next() ? rs.getInt(1) : null);
            if (result == null || result != 1) {
                throw new IllegalStateException("SELECT 1 未返回预期结果");
            }
            return ResponseEntity.ok(ApiResponse.ok(Map.of("status", "UP")));
        } catch (Exception e) {
            log.warn("就绪检查失败: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(ApiResponse.error(503, "数据库不可用"));
        }
    }
}
