package com.daemon.erp.datasource;

import com.daemon.erp.dev.DevInstanceManager;
import com.daemon.erp.legacy.adapter.NativeSiteQueryAdapter;
import com.daemon.erp.legacy.model.LegacyQueryResult;
import com.daemon.erp.legacy.model.LegacySite;
import org.apache.commons.dbcp2.BasicDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SQLite 数据源管理、原生兼容层接入和开发实例锁协同测试。
 */
class ErpDataSourceManagerTest {

    @TempDir
    Path tempDir;

    private String previousLockDir;
    private String previousRoot;
    private ErpDataSourceManager manager;

    @BeforeEach
    void setUp() {
        previousLockDir = System.getProperty("daemon.erp.lock.dir");
        previousRoot = System.getProperty("daemon.erp.root");
        System.setProperty("daemon.erp.lock.dir", tempDir.resolve("locks").toString());
    }

    @AfterEach
    void tearDown() {
        if (manager != null) {
            manager.close();
        }
        restoreProperty("daemon.erp.lock.dir", previousLockDir);
        restoreProperty("daemon.erp.root", previousRoot);
    }

    @Test
    void startsSqliteAndExecutesNativeQueryWithoutModifyingDatabase() throws Exception {
        Path database = ErpDataSourceTestSupport.copyDatabase(tempDir);
        String before = ErpDataSourceTestSupport.sha256(database);
        ErpDatabaseStatus status = new ErpDatabaseStatus();

        manager = ErpDataSourceManager.start(ErpDataSourceTestSupport.sqliteProperties(database), status);

        assertEquals(ErpDatabaseStatus.State.CONNECTED, status.state());
        try (Connection connection = manager.getConnection()) {
            assertFalse(connection.isClosed());
        }
        assertEquals(0, manager.activeConnections(), "获取并关闭连接后不得残留活动连接");

        NativeSiteQueryAdapter adapter = new NativeSiteQueryAdapter(manager.context());
        LegacyQueryResult<LegacySite> result = adapter.findSite("1000");
        assertEquals(LegacyQueryResult.Status.SUCCESS, result.status());
        assertEquals("MFG Company", result.value().description());

        manager.close();
        manager = null;
        assertEquals(ErpDatabaseStatus.State.CLOSED, status.state());
        assertEquals(before, ErpDataSourceTestSupport.sha256(database),
                "正常启动、查询和关闭不得修改数据库文件");
    }

    @Test
    void repeatedQueriesDoNotLeakConnections() throws Exception {
        Path database = ErpDataSourceTestSupport.copyDatabase(tempDir);
        manager = ErpDataSourceManager.start(
                ErpDataSourceTestSupport.sqliteProperties(database), new ErpDatabaseStatus());
        NativeSiteQueryAdapter adapter = new NativeSiteQueryAdapter(manager.context());

        for (int i = 0; i < 20; i++) {
            assertEquals(LegacyQueryResult.Status.SUCCESS, adapter.findSite("1000").status());
        }
        assertEquals(0, manager.activeConnections(), "重复查询后必须归还全部连接");
    }

    @Test
    void missingSqliteFileIsRejectedAndNotCreated() throws Exception {
        Path missing = tempDir.resolve("missing.db");
        ErpDatabaseStatus status = new ErpDatabaseStatus();

        ErpDataSourceException error = assertThrows(ErpDataSourceException.class,
                () -> ErpDataSourceManager.start(ErpDataSourceTestSupport.sqliteProperties(missing), status));

        assertTrue(error.getMessage().contains("SQLite"));
        assertFalse(Files.exists(missing), "不得由 JDBC 驱动静默创建空数据库");
        assertEquals(ErpDatabaseStatus.State.CONFIGURATION_ERROR, status.state());
    }

    @Test
    void corruptedSqliteFileIsRejected() throws Exception {
        Path database = tempDir.resolve("broken.db");
        Files.writeString(database, "not a sqlite database", StandardCharsets.UTF_8);
        ErpDatabaseStatus status = new ErpDatabaseStatus();

        ErpDataSourceException error = assertThrows(ErpDataSourceException.class,
                () -> ErpDataSourceManager.start(ErpDataSourceTestSupport.sqliteProperties(database), status));

        assertTrue(error.getMessage().contains("SQLite"));
        assertEquals(ErpDatabaseStatus.State.CONFIGURATION_ERROR, status.state());
    }

    @Test
    void missingRequiredTableIsRejected() throws Exception {
        Path database = ErpDataSourceTestSupport.copyDatabase(tempDir);
        try (Connection connection = DriverManager.getConnection(
                "jdbc:sqlite:" + database.toAbsolutePath().toString().replace('\\', '/'));
             Statement statement = connection.createStatement()) {
            statement.execute("drop table menu_mstr");
        }
        ErpDatabaseStatus status = new ErpDatabaseStatus();

        ErpDataSourceException error = assertThrows(ErpDataSourceException.class,
                () -> ErpDataSourceManager.start(ErpDataSourceTestSupport.sqliteProperties(database), status));

        assertTrue(error.getMessage().contains("必要表"));
        assertEquals(ErpDatabaseStatus.State.CONNECTION_FAILED, status.state());
    }

    @Test
    void closedDataSourceRejectsFurtherConnections() throws Exception {
        Path database = ErpDataSourceTestSupport.copyDatabase(tempDir);
        manager = ErpDataSourceManager.start(
                ErpDataSourceTestSupport.sqliteProperties(database), new ErpDatabaseStatus());
        manager.close();

        assertThrows(SQLException.class, () -> manager.getConnection());
    }

    @Test
    void runtimeConnectionFailureUpdatesStatus() throws Exception {
        ErpDatabaseStatus status = new ErpDatabaseStatus();
        BasicDataSource dataSource = ErpDataSourceManager.createDataSource(
                ErpDataSourceTestSupport.sqliteProperties(tempDir.resolve("unused.db")), status);
        dataSource.close();

        assertThrows(SQLException.class, dataSource::getConnection);
        assertEquals(ErpDatabaseStatus.State.RUNTIME_ERROR, status.state());
    }

    @Test
    void managedDevInstanceIsLockedForTheDataSourceLifetime() throws Exception {
        Path instance = tempDir.resolve("instance");
        Path data = instance.resolve("data/en");
        Files.createDirectories(data);
        Path database = data.resolve("bsdb.db");
        Files.copy(ErpDataSourceTestSupport.projectRoot().resolve("sf/data/en/bsdb.db"), database);
        Files.writeString(instance.resolve(DevInstanceManager.MARKER_FILE),
                "version=1\nid=stage-2-3-test\nlanguage=en\n", StandardCharsets.UTF_8);

        manager = ErpDataSourceManager.start(
                ErpDataSourceTestSupport.sqliteProperties(database), new ErpDatabaseStatus());

        try (DevInstanceManager.InstanceLock probe = DevInstanceManager.tryAcquireLock(instance)) {
            assertFalse(probe.held(), "后端运行期间开发实例锁必须被占用，reset 应被拒绝");
        }

        manager.close();
        manager = null;
        try (DevInstanceManager.InstanceLock probe = DevInstanceManager.tryAcquireLock(instance)) {
            assertTrue(probe.held(), "数据源关闭后必须释放实例锁");
        }
    }

    private static void restoreProperty(String name, String value) {
        if (value == null) {
            System.clearProperty(name);
        } else {
            System.setProperty(name, value);
        }
    }
}
