package com.cqwlw.maintenance;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.cqwlw.maintenance.mapper.MaintainRecordMapper;
import com.cqwlw.maintenance.util.TimeUtil;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 统计窗口聚合的真实 MySQL 口径（JSON 分类、签名、范围、90 天边界）。 */
@EnabledIfEnvironmentVariable(named = "DISPATCH_IT_MYSQL_SERVER_URL", matches = "^jdbc:mysql://.*")
class StatsAggregateIntegrationTest {

    private static String serverUrl;
    private static String username;
    private static String password;
    private static String databaseName;
    private static DataSource dataSource;
    private static SqlSessionTemplate sqlSession;

    @BeforeAll
    static void createDisposableDatabase() throws Exception {
        serverUrl = System.getenv("DISPATCH_IT_MYSQL_SERVER_URL");
        username = System.getenv().getOrDefault("DISPATCH_IT_MYSQL_USERNAME", "root");
        password = System.getenv().getOrDefault("DISPATCH_IT_MYSQL_PASSWORD", "");
        String serverPath = serverUrl.split("\\?", 2)[0];
        if (!serverPath.endsWith("/")) {
            throw new IllegalArgumentException("DISPATCH_IT_MYSQL_SERVER_URL 只能指向服务器，不得包含既有数据库名");
        }
        databaseName = "stats_it_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        try (Connection connection = DriverManager.getConnection(serverUrl, username, password);
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("CREATE DATABASE `" + databaseName
                    + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci");
        }
        try {
            dataSource = new SimpleDriverDataSource(new com.mysql.cj.jdbc.Driver(),
                    databaseUrl(serverUrl, databaseName), username, password);
            Flyway.configure().dataSource(dataSource).baselineOnMigrate(true).load().migrate();
            MybatisSqlSessionFactoryBean factory = new MybatisSqlSessionFactoryBean();
            factory.setDataSource(dataSource);
            MybatisConfiguration configuration = new MybatisConfiguration();
            configuration.setMapUnderscoreToCamelCase(true);
            MybatisPlusInterceptor pagination = new MybatisPlusInterceptor();
            pagination.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
            configuration.addInterceptor(pagination);
            configuration.addMapper(MaintainRecordMapper.class);
            factory.setConfiguration(configuration);
            sqlSession = new SqlSessionTemplate(factory.getObject());
        } catch (Exception e) {
            dropDisposableDatabase();
            throw e;
        }
    }

    @BeforeEach
    void cleanRecords() throws Exception {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.executeUpdate("DELETE FROM maintain_record");
        }
    }

    @AfterAll
    static void dropDisposableDatabase() {
        if (serverUrl == null || databaseName == null) {
            return;
        }
        try (Connection connection = DriverManager.getConnection(serverUrl, username, password);
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("DROP DATABASE IF EXISTS `" + databaseName + "`");
        } catch (Exception e) {
            throw new IllegalStateException("临时统计测试库清理失败: " + databaseName, e);
        }
    }

    @Test
    void aggregateClassifiesProblemCodesAndSignatures() throws Exception {
        LocalDateTime now = TimeUtil.now();
        insert("r_null", null, "w.png", "a.png", "p1", now);
        insert("r_empty", "", null, null, "p1", now);
        insert("r_blank_array", "[]", null, null, "p1", now);
        insert("r_s0", "[\"S0\"]", null, null, "p1", now);
        insert("r_s5", "[\"S5\"]", "w.png", "a.png", "p1", now);
        insert("r_bad_json", "not-json", null, null, "p1", now);
        insert("r_mixed", "[\"S0\",\"S5\"]", null, null, "p1", now);

        Map<String, Object> agg = mapper().aggregateWindow(now.minusDays(90), null);

        assertEquals(7L, num(agg.get("totalCount")));
        assertEquals(4L, num(agg.get("passCount")));
        assertEquals(2L, num(agg.get("dualCount")));
    }

    @Test
    void aggregateFiltersByPlatformScope() throws Exception {
        LocalDateTime now = TimeUtil.now();
        insert("r_p1", "[\"S0\"]", "w.png", "a.png", "p1", now);
        insert("r_p2", "[\"S5\"]", null, null, "p2", now);

        Map<String, Object> agg = mapper().aggregateWindow(now.minusDays(90), List.of("p1"));

        assertEquals(1L, num(agg.get("totalCount")));
        assertEquals(1L, num(agg.get("passCount")));
        assertEquals(1L, num(agg.get("dualCount")));
    }

    @Test
    void aggregateExcludesRowsOlderThanWindow() throws Exception {
        LocalDateTime now = TimeUtil.now();
        insert("r_old", "[\"S0\"]", null, null, "p1", now.minusDays(91));
        insert("r_new", "[\"S0\"]", null, null, "p1", now);

        Map<String, Object> agg = mapper().aggregateWindow(now.minusDays(90), null);

        assertEquals(1L, num(agg.get("totalCount")));
        assertEquals(1L, num(agg.get("passCount")));
    }

    private static MaintainRecordMapper mapper() {
        return sqlSession.getMapper(MaintainRecordMapper.class);
    }

    private static void insert(String id, String problemCodes, String workerSign, String assistantSign,
                               String workerPid, LocalDateTime checkoutTime) throws Exception {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(
                     "INSERT INTO maintain_record (id, created_at, checkout_time, problem_codes_json, "
                             + "worker_signature_url, assistant_signature_url, worker_platform_id) "
                             + "VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, id);
            ps.setObject(2, TimeUtil.now());
            ps.setObject(3, checkoutTime);
            ps.setString(4, problemCodes);
            ps.setString(5, workerSign);
            ps.setString(6, assistantSign);
            ps.setString(7, workerPid);
            ps.executeUpdate();
        }
    }

    private static long num(Object value) {
        return value instanceof Number n ? n.longValue() : 0L;
    }

    private static String databaseUrl(String baseUrl, String database) {
        int query = baseUrl.indexOf('?');
        return query < 0 ? baseUrl + database
                : baseUrl.substring(0, query) + database + baseUrl.substring(query);
    }
}
