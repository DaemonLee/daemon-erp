package com.daemon.erp.datasource;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ErpDataSourcePropertiesTest {

    @Test
    void disabledConfigurationSkipsValidation() {
        ErpDataSourceProperties properties = new ErpDataSourceProperties();
        properties.getSqlite().setPath("");
        properties.getMysql().setUrl("");

        properties.validate();

        assertFalse(properties.isEnabled());
        assertEquals("enabled=false, type=SQLITE, poolMax=5", properties.sanitizedDescription());
    }

    @Test
    void validSqliteConfigurationPasses() {
        ErpDataSourceProperties properties = ErpDataSourceTestSupport.sqliteProperties(
                java.nio.file.Paths.get("unused.db"));

        properties.validate();
        assertTrue(properties.isEnabled());
        assertEquals(ErpDataSourceType.SQLITE, properties.getType());
    }

    @Test
    void nullTypeIsRejected() {
        ErpDataSourceProperties properties = new ErpDataSourceProperties();
        properties.setEnabled(true);
        properties.setType(null);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, properties::validate);
        assertTrue(error.getMessage().contains("type"));
    }

    @Test
    void missingSqlitePathIsRejected() {
        ErpDataSourceProperties properties = new ErpDataSourceProperties();
        properties.setEnabled(true);
        properties.setType(ErpDataSourceType.SQLITE);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, properties::validate);
        assertTrue(error.getMessage().contains("sqlite.path"));
    }

    @Test
    void validMysqlConfigurationPassesAndSanitizedDescriptionHidesSecrets() {
        ErpDataSourceProperties properties = mysqlProperties();

        properties.validate();

        String description = properties.sanitizedDescription();
        assertTrue(description.contains("MYSQL"));
        assertFalse(description.contains("secret"));
        assertFalse(description.contains("jdbc:mysql"));
        assertFalse(description.contains("erp-user"));
    }

    @Test
    void invalidMysqlUrlIsRejected() {
        ErpDataSourceProperties properties = mysqlProperties();
        properties.getMysql().setUrl("jdbc:postgresql://localhost/erp");

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, properties::validate);
        assertTrue(error.getMessage().contains("jdbc:mysql://"));
    }

    @Test
    void missingMysqlCredentialsAreRejected() {
        ErpDataSourceProperties properties = mysqlProperties();
        properties.getMysql().setUsername("");
        properties.getMysql().setPassword("");

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, properties::validate);
        assertTrue(error.getMessage().contains("username"));
    }

    @Test
    void invalidPoolSettingsAreRejected() {
        ErpDataSourceProperties properties = ErpDataSourceTestSupport.sqliteProperties(
                java.nio.file.Paths.get("unused.db"));
        properties.getPool().setMaxSize(0);
        assertThrows(IllegalArgumentException.class, properties::validate);

        properties.getPool().setMaxSize(2);
        properties.getPool().setMinIdle(3);
        assertThrows(IllegalArgumentException.class, properties::validate);

        properties.getPool().setMinIdle(0);
        properties.getPool().setMaxWait(Duration.ZERO);
        assertThrows(IllegalArgumentException.class, properties::validate);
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
