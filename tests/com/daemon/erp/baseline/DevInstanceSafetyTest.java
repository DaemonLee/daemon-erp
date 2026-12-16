package com.daemon.erp.baseline;

import com.daemon.erp.dev.DevInstanceManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 开发实例互斥保护与备份/重置故障保护测试。
 */
class DevInstanceSafetyTest {

    @TempDir
    Path tempDir;

    private Path template;
    private Path instance;
    private Path backups;
    private Path db;

    @BeforeEach
    void setUp() throws Exception {
        template = TestSupport.minimalTemplate(tempDir, "en", "zh");
        instance = tempDir.resolve("instance");
        backups = tempDir.resolve("backups");
        DevInstanceManager.initialize(template, instance, "en");
        db = instance.resolve("data/en/bsdb.db");
    }

    @Test
    void resetIsRejectedWhileRuntimeLockIsHeldAndAllowedAfterRelease() throws Exception {
        createMarkerTable(db, "before-lock");

        try (DevInstanceManager.InstanceLock lock = DevInstanceManager.tryAcquireLock(instance)) {
            assertTrue(lock.held(), "测试应成功获取运行锁");
            assertThrows(DevInstanceManager.InstanceBusyException.class,
                    () -> DevInstanceManager.reset(template, instance, backups, null, true),
                    "运行锁被持有时必须拒绝重置");
        }

        assertEquals(1, countMarkers(db), "被拒绝的重置不得改变业务数据");
        assertTrue(Files.isRegularFile(instance.resolve("bs.cfg")), "实例配置必须保持可用");

        Path backup = DevInstanceManager.reset(template, instance, backups, null, true);
        assertTrue(Files.isDirectory(backup), "锁释放后应允许合法重置");
        assertTrue(DevInstanceManager.validate(instance).valid(), "重置后实例必须通过校验");
    }

    @Test
    void resetIsRejectedWhenSqliteWriteTransactionIsActive() throws Exception {
        createMarkerTable(db, "committed");
        String configBefore = Files.readString(instance.resolve("bs.cfg"), StandardCharsets.UTF_8);

        try (Connection con = TestSupport.sqlite(db)) {
            con.setAutoCommit(false);
            try (Statement st = con.createStatement()) {
                st.execute("insert into zz_test_marker values('uncommitted')");
            }

            assertThrows(DevInstanceManager.DatabaseBusyException.class,
                    () -> DevInstanceManager.reset(template, instance, backups, null, true),
                    "存在活动 SQLite 写事务时必须拒绝重置");
            con.rollback();
        }

        assertEquals(1, countMarkers(db), "被拒绝的重置不得写入或删除业务记录");
        assertEquals(configBefore, Files.readString(instance.resolve("bs.cfg"), StandardCharsets.UTF_8),
                "被拒绝的重置不得修改配置");
        assertFalse(Files.exists(backups), "数据库不安全时不应开始备份");
    }

    @Test
    void concurrentLockAttemptsAllowOnlyOneHolder() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch attempted = new CountDownLatch(2);
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                results.add(pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    try (DevInstanceManager.InstanceLock lock = DevInstanceManager.tryAcquireLock(instance)) {
                        boolean held = lock.held();
                        attempted.countDown();
                        attempted.await(5, TimeUnit.SECONDS);
                        return held;
                    }
                }));
            }
            start.countDown();
            int holders = 0;
            for (Future<Boolean> result : results) {
                if (Boolean.TRUE.equals(result.get(10, TimeUnit.SECONDS))) {
                    holders++;
                }
            }
            assertEquals(1, holders, "同一实例同一时刻只能有一个持锁者");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void backupDatabaseIsConsistentAndContainsNewBusinessRecords() throws Exception {
        createMarkerTable(db, "new-record");

        Path backup = DevInstanceManager.backup(instance, backups);
        Path backupDb = backup.resolve("data/en/bsdb.db");
        assertTrue(Files.isRegularFile(backupDb), "备份必须包含数据库");
        assertEquals(1, countMarkers(backupDb), "备份必须包含新增业务记录");
        try (Connection con = TestSupport.sqlite(backupDb);
             Statement st = con.createStatement();
             ResultSet rs = st.executeQuery("PRAGMA integrity_check;")) {
            assertTrue(rs.next());
            assertEquals("ok", rs.getString(1), "备份数据库必须通过完整性检查");
        }
        assertTrue(DevInstanceManager.validate(backup).valid(), "备份实例必须通过整体校验");
        assertFalse(Files.exists(backup.resolve("data/en/bsdb.db-wal")), "备份不得携带 WAL 等易失文件");
    }

    @Test
    void corruptTemplateAbortsResetAndKeepsOriginalInstanceUsable() throws Exception {
        createMarkerTable(db, "original-record");
        Files.writeString(template.resolve("data/en/bsdb.db"), "corrupted-template", StandardCharsets.UTF_8);

        IOException error = assertThrows(IOException.class,
                () -> DevInstanceManager.reset(template, instance, backups, null, true));
        assertTrue(error.getMessage().contains("重置失败"), "错误信息应说明重置失败");

        assertEquals(1, countMarkers(db), "模板损坏时原实例业务数据必须保留");
        assertTrue(TestSupport.readProperties(instance.resolve("bs.cfg")).get("LANGUAGE").equals("en"));
        assertTrue(DevInstanceManager.validate(instance).valid(), "原实例必须仍然可用");

        try (Stream<Path> stream = Files.list(backups)) {
            assertTrue(stream.anyMatch(Files::isDirectory), "失败前应已生成诊断备份");
        }
    }

    @Test
    void resetPreservesOriginalLanguageWhenNotSpecified() throws Exception {
        Path zhInstance = tempDir.resolve("instance-zh");
        DevInstanceManager.initialize(template, zhInstance, "zh");

        DevInstanceManager.reset(template, zhInstance, backups, null, true);

        assertEquals("zh", TestSupport.readProperties(zhInstance.resolve("bs.cfg")).get("LANGUAGE"));
        assertEquals("data/zh/bsdb.db", TestSupport.readProperties(zhInstance.resolve("bs.cfg")).get("DB"));
        assertTrue(Files.isRegularFile(zhInstance.resolve("data/zh/bsdb.db")));
    }

    @Test
    void overlappingDirectoriesAndSymlinksAreRejected() throws Exception {
        assertThrows(DevInstanceManager.UnsafeInstanceException.class,
                () -> DevInstanceManager.reset(template, instance, instance, "en", true),
                "备份目录不得等于实例目录");
        assertThrows(DevInstanceManager.UnsafeInstanceException.class,
                () -> DevInstanceManager.reset(template, instance, instance.resolve("backups"), "en", true),
                "备份目录不得位于实例目录内");
        assertThrows(DevInstanceManager.UnsafeInstanceException.class,
                () -> DevInstanceManager.initialize(instance, instance.resolve("nested"), "en"),
                "实例目录不得位于模板目录内");

        Path link = tempDir.resolve("instance-link");
        Files.createSymbolicLink(link, instance);
        assertThrows(DevInstanceManager.UnsafeInstanceException.class,
                () -> DevInstanceManager.reset(template, link, backups, "en", true),
                "符号链接实例目录必须被拒绝");
    }

    @Test
    void databaseSymlinkEscapingInstanceIsRejected() throws Exception {
        Path outside = tempDir.resolve("outside.db");
        Files.copy(db, outside);
        Path link = instance.resolve("data/en/link.db");
        Files.createSymbolicLink(link, outside);
        Files.writeString(instance.resolve("bs.cfg"), String.join("\n",
                "DBTYPE=sqlite",
                "DB=data/en/link.db",
                "USER=bs_user",
                "PASS=bspasswd",
                "IP=localhost",
                "PORT=3306",
                "DRIVER=org.sqlite.JDBC",
                "LANGUAGE=en",
                "COUNTRY=US",
                "") + "\n", StandardCharsets.UTF_8);

        assertFalse(DevInstanceManager.validate(instance).valid(), "符号链接数据库路径必须校验失败");
        assertThrows(DevInstanceManager.UnsafeInstanceException.class,
                () -> DevInstanceManager.reset(template, instance, backups, "en", true),
                "符号链接数据库路径不得参与重置");
    }

    @Test
    void staleLockFileDoesNotMakeInstancePermanentlyUnusable() throws Exception {
        try (DevInstanceManager.InstanceLock first = DevInstanceManager.tryAcquireLock(instance)) {
            assertTrue(first.held(), "首次获取锁应成功");
        }
        try (DevInstanceManager.InstanceLock second = DevInstanceManager.tryAcquireLock(instance)) {
            assertTrue(second.held(), "上次释放后遗留的锁文件不得阻止再次获取");
        }
    }

    @Test
    void backupIsRejectedWhileRuntimeLockIsHeld() throws Exception {
        try (DevInstanceManager.InstanceLock lock = DevInstanceManager.tryAcquireLock(instance)) {
            assertTrue(lock.held());
            assertThrows(DevInstanceManager.InstanceBusyException.class,
                    () -> DevInstanceManager.backup(instance, backups));
        }
        assertFalse(Files.exists(backups), "被拒绝的备份不得留下备份目录");
    }

    @Test
    void backupCapturesCommittedDataFromWalModeDatabase() throws Exception {
        try (Connection con = TestSupport.sqlite(db); Statement st = con.createStatement()) {
            st.execute("PRAGMA journal_mode=WAL;");
            st.execute("create table if not exists zz_test_marker(id text)");
            st.execute("insert into zz_test_marker values('wal-record')");

            Path backup = DevInstanceManager.backup(instance, backups);
            Path backupDb = backup.resolve("data/en/bsdb.db");
            assertEquals(1, countMarkers(backupDb), "WAL 中已提交的记录必须进入一致性备份");
            assertFalse(Files.exists(backup.resolve("data/en/bsdb.db-wal")),
                    "备份不得复制 WAL 易失文件");
            assertTrue(DevInstanceManager.validate(backup).valid());
        }
    }

    @Test
    void instanceLockIdentitySurvivesResetAndDirectoryMove() throws Exception {
        String id = markerId(instance);
        assertNotNull(id, "新建实例必须包含稳定 id");

        DevInstanceManager.reset(template, instance, backups, null, true);
        assertEquals(id, markerId(instance), "重置后实例 id 必须保持不变");

        Path moved = tempDir.resolve("moved-instance");
        Files.move(instance, moved);
        try (DevInstanceManager.InstanceLock lock = DevInstanceManager.tryAcquireLock(moved)) {
            assertTrue(lock.held());
            assertEquals("id-" + id + ".lock", lock.lockFile().getFileName().toString(),
                    "实例移动后仍应使用相同的稳定锁文件");
        }
    }

    private static String markerId(Path instance) throws IOException {
        java.util.Properties marker = new java.util.Properties();
        try (var in = Files.newInputStream(instance.resolve(DevInstanceManager.MARKER_FILE))) {
            marker.load(in);
        }
        return marker.getProperty("id");
    }

    private static void createMarkerTable(Path database, String value) throws SQLException {
        try (Connection con = TestSupport.sqlite(database); Statement st = con.createStatement()) {
            st.execute("create table if not exists zz_test_marker(id text)");
            st.execute("insert into zz_test_marker values('" + value + "')");
        }
    }

    private static int countMarkers(Path database) throws SQLException {
        try (Connection con = TestSupport.sqlite(database);
             Statement st = con.createStatement();
             ResultSet rs = st.executeQuery("select count(*) from zz_test_marker")) {
            assertNotNull(rs);
            return rs.next() ? rs.getInt(1) : -1;
        }
    }
}
