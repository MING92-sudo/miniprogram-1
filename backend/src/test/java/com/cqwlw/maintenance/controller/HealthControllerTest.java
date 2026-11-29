package com.cqwlw.maintenance.controller;

import com.cqwlw.maintenance.common.ApiResponse;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.core.ResultSetExtractor;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class HealthControllerTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final HealthController controller = new HealthController(jdbc);

    @Test
    void healthStaysShallowAndNeverQueriesDatabase() {
        ApiResponse<Map<String, Object>> resp = controller.health();

        assertEquals(0, resp.getCode());
        assertEquals("UP", resp.getData().get("status"));
        verifyNoInteractions(jdbc);
    }

    @Test
    void readyReturns200WhenDatabaseResponds() {
        when(jdbc.query(any(PreparedStatementCreator.class), any(ResultSetExtractor.class))).thenReturn(1);

        ResponseEntity<ApiResponse<Map<String, Object>>> resp = controller.ready();

        assertEquals(HttpStatus.OK, resp.getStatusCode());
        assertEquals(0, resp.getBody().getCode());
    }

    @Test
    void readyReturns503WhenDatabaseIsDown() {
        when(jdbc.query(any(PreparedStatementCreator.class), any(ResultSetExtractor.class)))
                .thenThrow(new DataAccessResourceFailureException("db down"));

        ResponseEntity<ApiResponse<Map<String, Object>>> resp = controller.ready();

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, resp.getStatusCode());
        assertEquals(503, resp.getBody().getCode());
    }

    @Test
    void readyQueryTimeoutIsTwoSeconds() throws Exception {
        when(jdbc.query(any(PreparedStatementCreator.class), any(ResultSetExtractor.class))).thenReturn(1);
        controller.ready();

        ArgumentCaptor<PreparedStatementCreator> cap = ArgumentCaptor.forClass(PreparedStatementCreator.class);
        verify(jdbc).query(cap.capture(), any(ResultSetExtractor.class));
        Connection con = mock(Connection.class);
        PreparedStatement ps = mock(PreparedStatement.class);
        when(con.prepareStatement("SELECT 1")).thenReturn(ps);
        cap.getValue().createPreparedStatement(con);
        verify(ps).setQueryTimeout(2);
    }
}
