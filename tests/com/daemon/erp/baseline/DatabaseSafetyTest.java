package com.daemon.erp.baseline;

import com.daemon.erp.dev.DaemonErpLauncher;
import com.daemon.erp.dev.DevInstanceManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 数据库安全与启动诊断测试：事务、完整性、启动只读性、口令不落日志。
 */
class DatabaseSafetyTest {

    @Test
    void transactionCommitAndRollbackBehaveCorrectly(@TempDir Path tempDir) throws Exception {
        Path db = TestSupport.copyTemplateDb(tempDir, "en");
        try (Connection con = TestSupport.sqlite(db)) {
            // 建表先提交，事务测试只针对 DML 的提交与回滚。
            try (Statement st = con.createStatement()) {
                st.execute("create table tx_test(id integer primary key, note text)");
            }
            con.setAutoCommit(false);
            try (Statement st = con.createStatement()) {
                st.execute("insert into tx_test(id, note) values(1, 'rolled-back')");
            }
            con.rollback();
            assertEquals(0, count(con, "tx_test"), "回滚后不应保留记录");

            try (Statement st = con.createStatement()) {
                st.execute("insert into tx_test(id, note) values(2, 'committed')");
            }
            con.commit();
            assertEquals(1, count(con, "tx_test"), "提交后应保留记录");
        }
    }

    @Test
    void sqliteIntegrityCheckPassesOnTemplateCopy(@TempDir Path tempDir) throws Exception {
        Path db = TestSupport.copyTemplateDb(tempDir, "en");
        try (Connection con = TestSupport.sqlite(db);
             Statement st = con.createStatement();
             ResultSet rs = st.executeQuery("PRAGMA integrity_check;")) {
            assertTrue(rs.next());
            assertEquals("ok", rs.getString(1));
        }
    }

    @Test
    void startupDiagnosticsDoNotModifyDatabase(@TempDir Path tempDir) throws Exception {
        Path instance = tempDir.resolve("instance");
        DevInstanceManager.initialize(TestSupport.projectRoot().resolve("sf"), instance, "en");
        Path db = instance.resolve("data/en/bsdb.db");
        String before = TestSupport.sha256(db);

        List<String> report = DaemonErpLauncher.collectDiagnostics(instance, instance, new String[0]);
        assertFalse(report.isEmpty(), "启动诊断应输出运行环境信息");

        String after = TestSupport.sha256(db);
        assertEquals(before, after, "启动诊断不得修改或重置数据库");

        String joined = String.join("\n", report);
        assertFalse(joined.contains("bspasswd"), "启动诊断不得输出数据库口令");
        assertTrue(joined.contains("数据库文件:"), "启动诊断应说明数据库文件位置");
    }

    @Test
    void startupDiagnosticsReportMissingConfigWithoutCreatingDirectories(@TempDir Path tempDir) throws Exception {
        Path empty = tempDir.resolve("empty");
        Files.createDirectories(empty);
        List<String> report = DaemonErpLauncher.collectDiagnostics(empty, empty, new String[0]);

        String joined = String.join("\n", report);
        assertTrue(joined.contains("bs.cfg") && joined.contains("[缺失]"),
                "缺少配置时诊断应明确指出 bs.cfg 缺失");
        assertFalse(Files.exists(empty.resolve("data")), "诊断不得创建 data 目录");
    }

    @Test
    void configOverrideIsResolvedRelativeToWorkingDirectory(@TempDir Path tempDir) {
        Path resolved = DaemonErpLauncher.resolveConfigFile(tempDir, new String[]{"-config", "custom.cfg"});
        assertEquals(tempDir.resolve("custom.cfg"), resolved);
    }

    @Test
    void devInstanceManagerRejectsInvalidLanguage(@TempDir Path tempDir) {
        Path instance = tempDir.resolve("instance");
        IllegalArgumentException error = org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class,
                () -> DevInstanceManager.initialize(TestSupport.projectRoot().resolve("sf"), instance, "xx"));
        assertTrue(error.getMessage().contains("不支持的语言"));
        assertFalse(Files.exists(instance), "非法语言不应创建实例目录");
    }

    private static int count(Connection con, String table) throws SQLException {
        try (Statement st = con.createStatement(); ResultSet rs = st.executeQuery("select count(*) from " + table)) {
            return rs.next() ? rs.getInt(1) : -1;
        }
    }
}
