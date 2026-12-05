package com.cqwlw.maintenance.config;

import org.flywaydb.core.Flyway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Flyway 启动策略：默认仅 migrate，并在 migrate 前清掉「失败迁移」的历史行； */
@Configuration
public class FlywayRepairConfig {

    private static final Logger log = LoggerFactory.getLogger(FlywayRepairConfig.class);

    private static final String SELECT_FAILED_SQL =
            "SELECT installed_rank, version, description FROM flyway_schema_history WHERE success = 0";
    /** 失败记录逐条按主键删（installed_rank 是主键），避免 sql_safe_updates=1 时被服务端拒绝。 */
    private static final String DELETE_FAILED_SQL =
            "DELETE FROM flyway_schema_history WHERE installed_rank = ?";
    /** V84 会给 contract_no 加唯一索引；重复号必须在 migrate 前人工订正，否则启动直接失败。 */
    private static final String DUPLICATE_CONTRACT_NO_SQL =
            "SELECT contract_no, COUNT(*) c, GROUP_CONCAT(id ORDER BY id) ids "
                    + "FROM maintenance_contract "
                    + "WHERE contract_no IS NOT NULL "
                    + "GROUP BY contract_no HAVING COUNT(*) > 1";
    /** MySQL 5.7：历史表不存在（首次部署） */
    private static final int TABLE_NOT_FOUND = 1146;

    @Bean
    public FlywayMigrationStrategy flywayMigrationStrategy(DataSource dataSource) {
        return flyway -> {
            assertNoDuplicateContractNo(dataSource);
            if (repairEnabled()) {
                flyway.repair();
            } else {
                clearFailedMigrations(dataSource);
            }
            flyway.migrate();
        };
    }

    /** 只读预检：空库（表不存在）跳过；存在重复合同时中止并给出可操作的修复清单。 */
    void assertNoDuplicateContractNo(DataSource dataSource) {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(DUPLICATE_CONTRACT_NO_SQL);
             ResultSet rs = ps.executeQuery()) {
            List<String> duplicates = new ArrayList<>();
            while (rs.next()) {
                duplicates.add(rs.getString(1) + " (ids: " + rs.getString(3) + ")");
            }
            if (!duplicates.isEmpty()) {
                throw new IllegalStateException("迁移中止：存在重复合同号，V84 唯一索引会失败。"
                        + "请先执行 scripts/fix-duplicate-contract-no.sql 人工订正：\n"
                        + String.join("\n", duplicates));
            }
        } catch (SQLException e) {
            // 首次部署时 maintenance_contract 尚未创建；其余 SQL 异常交回 Flyway 正常报错
            if (e.getErrorCode() == TABLE_NOT_FOUND) {
                return;
            }
            throw new IllegalStateException("迁移预检失败（重复合同号检查）: " + e.getMessage(), e);
        }
    }

    private static boolean repairEnabled() {
        String flag = System.getenv("FLYWAY_REPAIR");
        if (flag == null) {
            flag = System.getProperty("flyway.repair");
        }
        return Boolean.parseBoolean(flag);
    }

    /** 只做 DELETE，不做 checksum 对齐； */
    void clearFailedMigrations(DataSource dataSource) {
        try (Connection conn = dataSource.getConnection()) {
            List<Long> ranks = new ArrayList<>();
            List<String> labels = new ArrayList<>();
            try (PreparedStatement ps = conn.prepareStatement(SELECT_FAILED_SQL);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ranks.add(rs.getLong(1));
                    labels.add(rs.getString(2) + " (" + rs.getString(3) + ")");
                }
            }
            if (ranks.isEmpty()) {
                return;
            }
            int deleted = 0;
            try (PreparedStatement ps = conn.prepareStatement(DELETE_FAILED_SQL)) {
                for (Long rank : ranks) {
                    ps.setLong(1, rank);
                    deleted += ps.executeUpdate();
                }
            }
            log.warn("清理 {} 条失败迁移记录 {}，本次启动将重跑；已成功迁移的 checksum 仍严格校验（M6）", deleted, labels);
        } catch (SQLException e) {
            if (e.getErrorCode() == TABLE_NOT_FOUND) {
                return;
            }
            log.warn("清理失败迁移记录未完成，交回 Flyway 校验：{}（errorCode={}）", e.getMessage(), e.getErrorCode());
        }
    }
}
