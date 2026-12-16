package com.daemon.erp.baseline;

import com.daemon.erp.dev.DevInstanceManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * verify 对数据库类型、连接状态与完整性的校验测试。
 */
class DevInstanceVerifyTest {

    @TempDir
    Path tempDir;

    private Path template;
    private Path instance;
    private Path config;

    @BeforeEach
    void setUp() throws Exception {
        template = TestSupport.minimalTemplate(tempDir, "en");
        instance = tempDir.resolve("instance");
        DevInstanceManager.initialize(template, instance, "en");
        config = instance.resolve("bs.cfg");
    }

    @Test
    void validSqliteConfigurationPasses() {
        DevInstanceManager.ValidationResult result = DevInstanceManager.validate(instance);
        assertTrue(result.valid());
        assertTrue(result.integrityOk());
        assertTrue(result.notes().isEmpty());
    }

    @Test
    void missingSqliteDatabaseFailsAndIsNotCreated() throws Exception {
        Path db = instance.resolve("data/en/bsdb.db");
        Files.delete(db);

        DevInstanceManager.ValidationResult result = DevInstanceManager.validate(instance);

        assertFalse(result.valid());
        assertFalse(result.integrityOk());
        assertTrue(result.problems().stream().anyMatch(p -> p.contains("不存在")));
        assertFalse(Files.exists(db), "verify 不得自动创建空数据库");
    }

    @Test
    void corruptedSqliteDatabaseFails() throws Exception {
        Files.writeString(instance.resolve("data/en/bsdb.db"), "this is not a sqlite database",
                StandardCharsets.UTF_8);

        DevInstanceManager.ValidationResult result = DevInstanceManager.validate(instance);

        assertFalse(result.valid());
        assertTrue(result.problems().stream().anyMatch(p -> p.contains("SQLite")));
    }

    @Test
    void unknownDatabaseTypeFails() throws Exception {
        writeConfig("typo", "data/en/bsdb.db", "org.sqlite.JDBC", "3306");

        DevInstanceManager.ValidationResult result = DevInstanceManager.validate(instance);

        assertFalse(result.valid());
        assertTrue(result.problems().stream().anyMatch(p -> p.contains("不支持的数据库类型")));
    }

    @Test
    void blankDatabaseTypeFails() throws Exception {
        writeConfig("", "data/en/bsdb.db", "org.sqlite.JDBC", "3306");

        DevInstanceManager.ValidationResult result = DevInstanceManager.validate(instance);

        assertFalse(result.valid());
        assertTrue(result.problems().stream().anyMatch(p -> p.contains("数据库类型")));
    }

    @Test
    void mysqlConfigurationIsValidatedWithoutClaimingConnectionSuccess() throws Exception {
        writeConfig("mysql", "bsdb", "com.mysql.cj.jdbc.Driver", "3306");

        DevInstanceManager.ValidationResult result = DevInstanceManager.validate(instance);

        assertTrue(result.configurationOk());
        assertTrue(result.valid(), "MySQL 配置完整时应通过配置校验");
        assertFalse(result.integrityOk());
        assertTrue(result.notes().stream().anyMatch(n -> n.contains("配置检查通过，连接未验证")),
                "必须明确区分配置校验与连接验证");
    }

    @Test
    void mysqlInvalidPortFails() throws Exception {
        writeConfig("mysql", "bsdb", "com.mysql.cj.jdbc.Driver", "not-a-port");

        DevInstanceManager.ValidationResult result = DevInstanceManager.validate(instance);

        assertFalse(result.valid());
        assertTrue(result.problems().stream().anyMatch(p -> p.contains("端口")));
    }

    @Test
    void validatesWalModeDatabaseAfterAllConnectionsClose() throws Exception {
        try (java.sql.Connection con = TestSupport.sqlite(instance.resolve("data/en/bsdb.db"));
             java.sql.Statement st = con.createStatement()) {
            st.execute("PRAGMA journal_mode=WAL;");
            st.execute("PRAGMA wal_checkpoint(TRUNCATE);");
        }

        DevInstanceManager.ValidationResult result = DevInstanceManager.validate(instance);
        assertTrue(result.valid(), "WAL 模式实例在无活动连接时仍应通过校验: " + result.problems());
    }

    private void writeConfig(String dbType, String db, String driver, String port) throws Exception {
        Files.writeString(config, String.join("\n",
                "DBTYPE=" + dbType,
                "DB=" + db,
                "USER=bs_user",
                "PASS=bspasswd",
                "IP=127.0.0.1",
                "PORT=" + port,
                "DRIVER=" + driver,
                "LANGUAGE=en",
                "COUNTRY=US",
                "") + "\n", StandardCharsets.UTF_8);
    }
}
