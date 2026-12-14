package com.daemon.erp.baseline;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 工程基础测试：资源、配置、SQLite 驱动与模板数据库基础数据。
 */
class ProjectBaselineTest {

    @Test
    void internationalizationResourceIsLoadable() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/resources/bs.properties")) {
            assertNotNull(in, "resources/bs.properties 应随构建复制到 classpath");
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(text.contains("global.message.1001=No Records found"),
                    "基础英文消息资源应存在");
        }
    }

    @Test
    void sqliteJdbcDriverIsAvailable() throws Exception {
        Class.forName("org.sqlite.JDBC");
        try (Connection ignored = DriverManager.getConnection("jdbc:sqlite::memory:")) {
            assertNotNull(ignored, "SQLite 内存连接应建立成功");
        }
    }

    @Test
    void sqliteConfigTemplateIsValid() throws Exception {
        Map<String, String> cfg = TestSupport.readProperties(
                TestSupport.projectRoot().resolve("scripts").resolve("bs.cfg.sqlite.linux"));
        assertEquals("sqlite", cfg.get("DBTYPE"));
        assertEquals("org.sqlite.JDBC", cfg.get("DRIVER"));
        assertNotNull(cfg.get("DB"));
        assertTrue(cfg.get("DB").endsWith("bsdb.db"));
        assertTrue(cfg.containsKey("LANGUAGE"));
        assertTrue(cfg.containsKey("COUNTRY"));
    }

    @Test
    void templateDatabaseContainsBaselineMasterData(@TempDir Path tempDir) throws Exception {
        Path db = TestSupport.copyTemplateDb(tempDir, "en");
        try (Connection con = TestSupport.sqlite(db)) {
            assertEquals("ok", scalar(con, "PRAGMA integrity_check;"));
            for (String table : List.of("user_mstr", "menu_mstr", "menu_tree",
                    "perm_mstr", "site_mstr", "item_mstr", "ov_ctrl")) {
                assertTrue(tableExists(con, table), "模板数据库缺少表: " + table);
            }
            assertEquals(2, count(con, "user_mstr"));
            assertEquals(1, countWhere(con, "user_mstr", "user_id = 'admin'"));
            assertTrue(count(con, "menu_mstr") > 0, "菜单表应包含数据");
            assertTrue(count(con, "menu_tree") > 0, "菜单树应包含数据");
            assertTrue(count(con, "perm_mstr") > 0, "权限表应包含数据");
            assertEquals(1, count(con, "site_mstr"), "模板应包含默认组织/站点");
            assertEquals("7.0", scalar(con, "select ov_version from ov_ctrl limit 1"),
                    "模板数据库的 BlueSeer 兼容版本应为 7.0");
        }
    }

    @Test
    void netBeansJasperReferenceMatchesLocalJar() throws Exception {
        String props = java.nio.file.Files.readString(
                TestSupport.projectRoot().resolve("nbproject").resolve("project.properties"),
                StandardCharsets.UTF_8);
        assertTrue(props.contains("jasperreports-6.20.6.jar"),
                "NetBeans 工程应引用本地实际存在的 jasperreports-6.20.6.jar");
        assertTrue(!props.contains("jasperreports-7.0.7.jar"),
                "不应继续引用不存在的 jasperreports-7.0.7.jar");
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
        return scalarInt(con, "select count(*) from " + table);
    }

    private static int countWhere(Connection con, String table, String where) throws SQLException {
        return scalarInt(con, "select count(*) from " + table + " where " + where);
    }

    private static int scalarInt(Connection con, String sql) throws SQLException {
        try (Statement st = con.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            return rs.next() ? rs.getInt(1) : -1;
        }
    }

    private static String scalar(Connection con, String sql) throws SQLException {
        try (Statement st = con.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            return rs.next() ? rs.getString(1) : "";
        }
    }
}
