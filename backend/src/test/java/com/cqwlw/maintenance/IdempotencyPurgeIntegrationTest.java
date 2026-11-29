package com.cqwlw.maintenance;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.cqwlw.maintenance.entity.IdempotencyKey;
import com.cqwlw.maintenance.mapper.IdempotencyKeyMapper;
import com.cqwlw.maintenance.service.IdempotencyService;
import com.cqwlw.maintenance.util.TimeUtil;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** 幂等表清理 SQL 语义：只删过期且已完成行，保留 response_json IS NULL 的在途/需人工核对行。需真实 MySQL 环境。 */
@EnabledIfEnvironmentVariable(named = "IDEMPOTENCY_IT_MYSQL_SERVER_URL", matches = "^jdbc:mysql://.*")
class IdempotencyPurgeIntegrationTest {

    private static String serverUrl;
    private static String username;
    private static String password;
    private static String databaseName;
    private static DataSource dataSource;
    private static IdempotencyKeyMapper mapper;

    @BeforeAll
    static void createDisposableDatabase() throws Exception {
        serverUrl = System.getenv("IDEMPOTENCY_IT_MYSQL_SERVER_URL");
        username = System.getenv().getOrDefault("IDEMPOTENCY_IT_MYSQL_USERNAME", "root");
        password = System.getenv().getOrDefault("IDEMPOTENCY_IT_MYSQL_PASSWORD", "");
        String serverPath = serverUrl.split("\\?", 2)[0];
        String authority = serverPath.substring("jdbc:mysql://".length());
        if (!serverPath.endsWith("/") || authority.indexOf('/') != authority.length() - 1) {
            throw new IllegalArgumentException("IDEMPOTENCY_IT_MYSQL_SERVER_URL 只能指向服务器，不得包含既有数据库名");
        }
        databaseName = "idem_purge_it_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        try (Connection c = DriverManager.getConnection(serverUrl, username, password);
             Statement s = c.createStatement()) {
            s.executeUpdate("CREATE DATABASE `" + databaseName + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci");
        }
        try {
            String dbUrl = serverPath + databaseName + "?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai";
            dataSource = new SimpleDriverDataSource(new com.mysql.cj.jdbc.Driver(), dbUrl, username, password);
            Flyway.configure().dataSource(dataSource).baselineOnMigrate(true).load().migrate();
            MybatisSqlSessionFactoryBean factory = new MybatisSqlSessionFactoryBean();
            factory.setDataSource(dataSource);
            MybatisConfiguration configuration = new MybatisConfiguration();
            configuration.setMapUnderscoreToCamelCase(true);
            configuration.addMapper(IdempotencyKeyMapper.class);
            factory.setConfiguration(configuration);
            SqlSessionTemplate sqlSession = new SqlSessionTemplate(factory.getObject());
            mapper = sqlSession.getMapper(IdempotencyKeyMapper.class);
        } catch (Exception e) {
            dropDatabase();
            throw e;
        }
    }

    @BeforeEach
    void cleanRows() throws Exception {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.executeUpdate("DELETE FROM idempotency_key");
        }
    }

    @AfterAll
    static void dropDatabase() {
        if (serverUrl == null || databaseName == null) {
            return;
        }
        try (Connection c = DriverManager.getConnection(serverUrl, username, password);
             Statement s = c.createStatement()) {
            s.executeUpdate("DROP DATABASE IF EXISTS `" + databaseName + "`");
        } catch (Exception e) {
            throw new IllegalStateException("临时清理测试库删除失败: " + databaseName, e);
        }
    }

    private void insert(String key, LocalDateTime createdAt, String responseJson) throws Exception {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO idempotency_key(idem_key, fingerprint, owner_token, response_json, created_at) "
                             + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, key);
            ps.setString(2, "fp");
            ps.setString(3, "owner");
            ps.setString(4, responseJson);
            ps.setTimestamp(5, Timestamp.valueOf(createdAt));
            ps.executeUpdate();
        }
    }

    @Test
    void purgeKeepsNeedReviewAndRecentRows() throws Exception {
        LocalDateTime eightDaysAgo = TimeUtil.now().minusDays(8);
        LocalDateTime oneDayAgo = TimeUtil.now().minusDays(1);
        insert("old-completed", eightDaysAgo, "{\"ok\":true}");
        insert("old-needs-review", eightDaysAgo, null); // 需人工核对终态，必须保留
        insert("recent-completed", oneDayAgo, "{\"ok\":true}");

        int deleted = mapper.purgeCompletedBefore(TimeUtil.now().minusDays(7), 5000);

        assertEquals(1, deleted);
        assertNull(mapper.selectById("old-completed"));
        assertNotNull(mapper.selectById("old-needs-review"));
        assertNotNull(mapper.selectById("recent-completed"));
    }
}
