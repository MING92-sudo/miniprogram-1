package com.cqwlw.maintenance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cqwlw.maintenance.config.AppProperties;
import com.cqwlw.maintenance.entity.AppFile;
import com.cqwlw.maintenance.mapper.AppFileMapper;
import com.cqwlw.maintenance.util.TimeUtil;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 文件引用治理：只读扫描，不删除；4 年留存到期仅进入报告。 */
@Service
public class FileGovernanceService {

    private static final Pattern FILE_ID = Pattern.compile("file_[A-Za-z0-9_-]{4,}");

    private final DataSource dataSource;
    private final AppFileMapper fileMapper;
    private final AppProperties props;

    public FileGovernanceService(DataSource dataSource, AppFileMapper fileMapper, AppProperties props) {
        this.dataSource = dataSource;
        this.fileMapper = fileMapper;
        this.props = props;
    }

    public Map<String, Object> report(int olderThanDays) {
        int days = Math.max(0, olderThanDays);
        LocalDateTime cutoff = TimeUtil.now().minusDays(days);
        Set<String> referenced = references();
        List<AppFile> files = fileMapper.selectList(new LambdaQueryWrapper<>());
        int orphans = 0;
        int retentionExpired = 0;
        List<Map<String, Object>> sample = new ArrayList<>();
        for (AppFile f : files) {
            if (referenced.contains(f.id)) {
                continue;
            }
            if (f.createdAt != null && f.createdAt.isAfter(cutoff)) {
                continue;
            }
            orphans++;
            boolean expired = f.retentionUntil != null && !f.retentionUntil.isAfter(TimeUtil.now());
            if (expired) {
                retentionExpired++;
            }
            if (sample.size() < 50) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", f.id);
                row.put("contentType", f.contentType);
                row.put("sizeBytes", f.sizeBytes);
                row.put("createdAt", TimeUtil.format(f.createdAt));
                row.put("retentionUntil", f.retentionUntil == null ? "" : TimeUtil.format(f.retentionUntil));
                row.put("retentionExpired", expired);
                sample.add(row);
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("totalFiles", files.size());
        out.put("referencedFiles", referenced.size());
        out.put("orphanCandidates", orphans);
        out.put("retentionExpired", retentionExpired);
        out.put("olderThanDays", days);
        out.put("retentionYears", props.getFileRetentionYears());
        out.put("purgeMode", "REPORT_ONLY");
        out.put("sample", sample);
        return out;
    }

    /** 扫描已知直接引用列与 JSON/URL 文本；失败直接报错，避免报告口径漂移。 */
    private Set<String> references() {
        Set<String> refs = new HashSet<>();
        try (Connection conn = dataSource.getConnection()) {
            collectIds(conn, "SELECT signature_file_id FROM sys_employee", refs);
            collectIds(conn, "SELECT supervision_report_file_id FROM handover_order "
                    + "UNION ALL SELECT quality_certificate_file_id FROM handover_order "
                    + "UNION ALL SELECT maintenance_manual_file_id FROM handover_order", refs);
            collectIds(conn, "SELECT inspection_report_file_id FROM elevator", refs);
            collectIds(conn, "SELECT file_id FROM handover_doc "
                    + "UNION ALL SELECT file_id FROM handover_photo", refs);
            collectIds(conn, "SELECT signature_file_id FROM maintain_record "
                    + "UNION ALL SELECT archive_file_id FROM maintain_record", refs);
            collectText(conn, "SELECT items_json, photos_json, report_payload_json, "
                    + "preview_context, worker_signature_url, assistant_signature_url, "
                    + "signature_url FROM maintain_record", refs);
            collectText(conn, "SELECT photos, repair_photos, signature, worker_signature FROM fault", refs);
        } catch (SQLException e) {
            throw new IllegalStateException("文件引用扫描失败: " + e.getMessage(), e);
        }
        return refs;
    }

    private static void collectIds(Connection conn, String sql, Set<String> refs) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            int cols = rs.getMetaData().getColumnCount();
            while (rs.next()) {
                for (int i = 1; i <= cols; i++) {
                    String v = rs.getString(i);
                    if (v != null && !v.isBlank()) {
                        refs.add(v.trim());
                    }
                }
            }
        }
    }

    private static void collectText(Connection conn, String sql, Set<String> refs) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            int cols = rs.getMetaData().getColumnCount();
            while (rs.next()) {
                for (int i = 1; i <= cols; i++) {
                    String v = rs.getString(i);
                    if (v == null || v.isBlank()) {
                        continue;
                    }
                    Matcher m = FILE_ID.matcher(v);
                    while (m.find()) {
                        refs.add(m.group());
                    }
                }
            }
        }
    }
}
