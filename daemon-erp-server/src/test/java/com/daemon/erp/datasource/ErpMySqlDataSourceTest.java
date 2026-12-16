package com.daemon.erp.datasource;

import org.apache.commons.dbcp2.BasicDataSource;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MySQL 配置、驱动、连接池参数和连接失败的验证。
 * 当前环境没有可用 MySQL 实例，因此不包含真实 MySQL 查询测试。
 */
class ErpMySqlDataSourceTest {

    @Test
    void mysqlDriverIsAvailable() throws Exception {
        Class.forName("com.mysql.cj.jdbc.Driver");
    }

    @Test
    void validMysqlConfigurationPassesValidation() {
        mysqlProperties().validate();
    }

    @Test
    void missingMysqlConfigurationIsRejected() {
        ErpDataSourceProperties properties = new ErpDataSourceProperties();
        properties.setEnabled(true);
        properties.setType(ErpDataSourceType.MYSQL);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, properties::validate);
        assertTrue(error.getMessage().contains("mysql"));
    }

    @Test
    void dataSourceFactoryAppliesPoolSettingsAndCanBeClosed() throws Exception {
        ErpDataSourceProperties properties = mysqlProperties();
        properties.getPool().setMaxSize(3);
        properties.getPool().setMinIdle(1);
        properties.getPool().setMaxWait(Duration.ofMillis(750));

        BasicDataSource dataSource = ErpDataSourceManager.createDataSource(properties, new ErpDatabaseStatus());

        assertEquals("com.mysql.cj.jdbc.Driver", dataSource.getDriverClassName());
        assertEquals(properties.getMysql().getUrl(), dataSource.getUrl());
        assertEquals(properties.getMysql().getUsername(), dataSource.getUsername());
        assertEquals(3, dataSource.getMaxTotal());
        assertEquals(1, dataSource.getMinIdle());
        assertEquals(750, dataSource.getMaxWaitMillis());

        dataSource.close();
        assertTrue(dataSource.isClosed());
        assertThrows(SQLException.class, dataSource::getConnection);
    }

    @Test
    void connectionFailureIsReportedWithinTimeoutWithoutLeakingPassword() {
        ErpDataSourceProperties properties = mysqlProperties();
        properties.getMysql().setUrl("jdbc:mysql://127.0.0.1:1/erp");
        properties.getMysql().setPassword("top-secret-password");
        properties.setConnectTimeout(Duration.ofMillis(300));
        properties.getPool().setMaxWait(Duration.ofMillis(300));
        ErpDatabaseStatus status = new ErpDatabaseStatus();

        long start = System.nanoTime();
        ErpDataSourceException error = assertThrows(ErpDataSourceException.class,
                () -> ErpDataSourceManager.start(properties, status));
        long elapsedMillis = (System.nanoTime() - start) / 1_000_000;

        assertEquals(ErpDatabaseStatus.State.CONNECTION_FAILED, status.state());
        assertTrue(elapsedMillis < 5000, "连接失败必须在合理超时内返回，实际: " + elapsedMillis + "ms");
        assertFalse(error.getMessage().contains("top-secret-password"));
        assertFalse(status.detail().contains("top-secret-password"));
    }

    private static ErpDataSourceProperties mysqlProperties() {
        ErpDataSourceProperties properties = new ErpDataSourceProperties();
        properties.setEnabled(true);
        properties.setType(ErpDataSourceType.MYSQL);
        properties.getMysql().setUrl("jdbc:mysql://127.0.0.1:3306/erp");
        properties.getMysql().setUsername("erp-user");
        properties.getMysql().setPassword("secret");
        return properties;
    }
}
