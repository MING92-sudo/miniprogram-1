package com.cqwlw.maintenance;

import com.cqwlw.maintenance.config.FlywayRepairConfig;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 这里保证启动前先做重复合同号预检、再清掉失败行，不做 checksum 对齐。 */
class FlywayRepairConfigTest {

    @AfterEach
    void clearFlag() {
        System.clearProperty("flyway.repair");
    }

    /** 预检查询：默认无重复合同。 */
    private static void stubNoDuplicateContracts(Connection conn) throws SQLException {
        PreparedStatement preflight = mock(PreparedStatement.class);
        ResultSet rs = mock(ResultSet.class);
        when(conn.prepareStatement(contains("FROM maintenance_contract"))).thenReturn(preflight);
        when(preflight.executeQuery()).thenReturn(rs);
        when(rs.next()).thenReturn(false);
    }

    @Test
    void clearsFailedRowsByPrimaryKeyThenMigrates() throws Exception {
        DataSource dataSource = mock(DataSource.class);
        Connection conn = mock(Connection.class);
        PreparedStatement select = mock(PreparedStatement.class);
        ResultSet rs = mock(ResultSet.class);
        PreparedStatement delete = mock(PreparedStatement.class);

        when(dataSource.getConnection()).thenReturn(conn);
        stubNoDuplicateContracts(conn);
        when(conn.prepareStatement(contains("SELECT installed_rank"))).thenReturn(select);
        when(conn.prepareStatement(contains("DELETE FROM flyway_schema_history"))).thenReturn(delete);
        when(select.executeQuery()).thenReturn(rs);
        when(rs.next()).thenReturn(true, false);
        when(rs.getLong(1)).thenReturn(22L);
        when(rs.getString(2)).thenReturn("22");
        when(rs.getString(3)).thenReturn("elevator project name");
        when(delete.executeUpdate()).thenReturn(1);

        Flyway flyway = mock(Flyway.class);
        new FlywayRepairConfig().flywayMigrationStrategy(dataSource).migrate(flyway);

        verify(delete).setLong(1, 22L);
        verify(delete).executeUpdate();
        verify(flyway).migrate();
        verify(flyway, never()).repair();
    }

    @Test
    void blocksMigrationWhenContractNoDuplicatesExist() throws Exception {
        DataSource dataSource = mock(DataSource.class);
        Connection conn = mock(Connection.class);
        PreparedStatement preflight = mock(PreparedStatement.class);
        ResultSet rs = mock(ResultSet.class);

        when(dataSource.getConnection()).thenReturn(conn);
        when(conn.prepareStatement(contains("FROM maintenance_contract"))).thenReturn(preflight);
        when(preflight.executeQuery()).thenReturn(rs);
        when(rs.next()).thenReturn(true, false);
        when(rs.getString(1)).thenReturn("E2E-CT-1");
        when(rs.getString(3)).thenReturn("ct_a,ct_b");

        Flyway flyway = mock(Flyway.class);
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> new FlywayRepairConfig().flywayMigrationStrategy(dataSource).migrate(flyway));

        assertTrue(e.getMessage().contains("重复合同号"));
        assertTrue(e.getMessage().contains("E2E-CT-1"));
        verify(flyway, never()).migrate();
    }

    @Test
    void keepsHistoryUntouchedWhenNoMigrationFailed() throws Exception {
        DataSource dataSource = mock(DataSource.class);
        Connection conn = mock(Connection.class);
        PreparedStatement select = mock(PreparedStatement.class);
        ResultSet rs = mock(ResultSet.class);

        when(dataSource.getConnection()).thenReturn(conn);
        when(conn.prepareStatement(anyString())).thenReturn(select);
        when(select.executeQuery()).thenReturn(rs);
        when(rs.next()).thenReturn(false);

        Flyway flyway = mock(Flyway.class);
        new FlywayRepairConfig().flywayMigrationStrategy(dataSource).migrate(flyway);

        verify(conn, never()).prepareStatement(contains("DELETE FROM flyway_schema_history"));
        verify(flyway).migrate();
    }

    @Test
    void toleratesMissingHistoryTableOnFirstDeploy() throws Exception {
        DataSource dataSource = mock(DataSource.class);
        Connection conn = mock(Connection.class);

        when(dataSource.getConnection()).thenReturn(conn);
        when(conn.prepareStatement(anyString())).thenThrow(
                new SQLException("Table 'maintenance.flyway_schema_history' doesn't exist", "42S02", 1146));

        Flyway flyway = mock(Flyway.class);
        new FlywayRepairConfig().flywayMigrationStrategy(dataSource).migrate(flyway);

        verify(flyway).migrate();
    }

    @Test
    void repairFlagStillTakesPrecedence() throws Exception {
        System.setProperty("flyway.repair", "true");
        DataSource dataSource = mock(DataSource.class);
        Connection conn = mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(conn);
        stubNoDuplicateContracts(conn);

        Flyway flyway = mock(Flyway.class);
        new FlywayRepairConfig().flywayMigrationStrategy(dataSource).migrate(flyway);

        verify(flyway).repair();
        verify(flyway).migrate();
    }
}
