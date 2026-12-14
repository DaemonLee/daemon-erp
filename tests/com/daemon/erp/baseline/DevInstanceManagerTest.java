package com.daemon.erp.baseline;

import com.daemon.erp.dev.DevInstanceManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 开发实例安全测试：初始化不覆盖、重复初始化、重置备份、语言选择与实例隔离。
 */
class DevInstanceManagerTest {

    private static Path template() {
        return TestSupport.projectRoot().resolve("sf");
    }

    @Test
    void initCreatesInstanceAndRefusesToOverwriteExistingDatabase(@TempDir Path tempDir) throws Exception {
        Path instance = tempDir.resolve("instance");
        DevInstanceManager.initialize(template(), instance, "en");

        assertTrue(Files.isRegularFile(instance.resolve("bs.cfg")));
        assertTrue(Files.isRegularFile(instance.resolve(DevInstanceManager.MARKER_FILE)));
        assertTrue(Files.isDirectory(instance.resolve("jasper")));
        assertTrue(Files.isDirectory(instance.resolve("edi")));

        Path db = instance.resolve("data/en/bsdb.db");
        assertTrue(Files.isRegularFile(db));
        createMarkerTable(db, "keep-me");

        assertThrows(DevInstanceManager.InstanceExistsException.class,
                () -> DevInstanceManager.initialize(template(), instance, "en"),
                "已存在实例时必须拒绝覆盖");

        try (Connection con = TestSupport.sqlite(db)) {
            assertEquals(1, count(con, "zz_test_marker"), "重复初始化不得删除已有业务数据");
        }
    }

    @Test
    void resetRequiresConfirmationAndBacksUpOldInstance(@TempDir Path tempDir) throws Exception {
        Path instance = tempDir.resolve("instance");
        Path backups = tempDir.resolve("backups");
        DevInstanceManager.initialize(template(), instance, "en");
        Path db = instance.resolve("data/en/bsdb.db");
        createMarkerTable(db, "old-data");

        assertThrows(DevInstanceManager.ConfirmationRequiredException.class,
                () -> DevInstanceManager.reset(template(), instance, backups, "en", false),
                "未确认时不得删除或重建实例");
        assertTrue(Files.isRegularFile(db), "未确认时数据库必须保持不变");

        Path backup = DevInstanceManager.reset(template(), instance, backups, "en", true);
        assertTrue(Files.isDirectory(backup), "重置前必须生成备份目录");
        Path backupDb = backup.resolve("data/en/bsdb.db");
        assertTrue(Files.isRegularFile(backupDb), "备份应包含原数据库");
        try (Connection con = TestSupport.sqlite(backupDb)) {
            assertEquals(1, count(con, "zz_test_marker"), "备份数据库应保留原业务数据");
        }

        Path freshDb = instance.resolve("data/en/bsdb.db");
        try (Connection con = TestSupport.sqlite(freshDb)) {
            assertFalse(tableExists(con, "zz_test_marker"), "重置后应是干净的模板数据库");
        }
        assertTrue(DevInstanceManager.validate(instance).valid(), "重置后的实例应通过校验");
    }

    @Test
    void resetRefusesDirectoriesWithoutDaemonMarker(@TempDir Path tempDir) throws Exception {
        Path fake = tempDir.resolve("not-daemon");
        Files.createDirectories(fake);
        Files.writeString(fake.resolve("bs.cfg"), "DBTYPE=sqlite\n", StandardCharsets.UTF_8);

        assertThrows(DevInstanceManager.UnsafeInstanceException.class,
                () -> DevInstanceManager.reset(template(), fake, tempDir.resolve("backups"), "en", true));
        assertTrue(Files.isRegularFile(fake.resolve("bs.cfg")), "非 DaemonERP 目录不得被删除");
    }

    @Test
    void languageSelectionUpdatesConfigAndDatabasePath(@TempDir Path tempDir) throws Exception {
        Path instance = tempDir.resolve("instance-zh");
        DevInstanceManager.initialize(template(), instance, "zh");

        Map<String, String> cfg = TestSupport.readProperties(instance.resolve("bs.cfg"));
        assertEquals("sqlite", cfg.get("DBTYPE"));
        assertEquals("data/zh/bsdb.db", cfg.get("DB"));
        assertEquals("zh", cfg.get("LANGUAGE"));
        assertEquals("CN", cfg.get("COUNTRY"));
        assertTrue(Files.isRegularFile(instance.resolve("data/zh/bsdb.db")));
        assertTrue(DevInstanceManager.validate(instance).valid(), "中文模板实例应通过校验");
    }

    @Test
    void verificationReportsBaselineCounts(@TempDir Path tempDir) throws Exception {
        Path instance = tempDir.resolve("instance");
        DevInstanceManager.initialize(template(), instance, "en");
        DevInstanceManager.ValidationResult result = DevInstanceManager.validate(instance);

        assertTrue(result.valid());
        assertTrue(result.integrityOk());
        assertTrue(result.adminUserPresent());
        assertEquals(2, result.userCount());
        assertTrue(result.menuCount() > 0);
        assertTrue(result.menuTreeCount() > 0);
        assertTrue(result.permissionCount() > 0);
        assertEquals(1, result.siteCount());
        assertEquals("7.0", result.upstreamVersion());
    }

    @Test
    void testInstancesStayInsideTempDirectory(@TempDir Path tempDir) throws Exception {
        Path instance = tempDir.resolve("isolated-instance");
        DevInstanceManager.initialize(template(), instance, "en");

        assertTrue(instance.startsWith(tempDir), "测试实例必须位于临时目录");
        assertFalse(instance.startsWith(TestSupport.projectRoot().resolve("dev")),
                "测试不得写入长期开发实例 dev/instance");
        assertNotNull(DevInstanceManager.readLanguage(instance));
    }

    private static void createMarkerTable(Path db, String value) throws SQLException {
        try (Connection con = TestSupport.sqlite(db); Statement st = con.createStatement()) {
            st.execute("create table if not exists zz_test_marker(id text)");
            st.execute("insert into zz_test_marker values('" + value + "')");
        }
    }

    private static boolean tableExists(Connection con, String table) throws SQLException {
        try (var ps = con.prepareStatement("select name from sqlite_master where type='table' and name=?")) {
            ps.setString(1, table);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static int count(Connection con, String table) throws SQLException {
        try (Statement st = con.createStatement(); ResultSet rs = st.executeQuery("select count(*) from " + table)) {
            return rs.next() ? rs.getInt(1) : -1;
        }
    }
}
