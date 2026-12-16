package com.daemon.erp.legacy;

import com.daemon.erp.legacy.adapter.NativeSiteQueryAdapter;
import com.daemon.erp.legacy.context.LegacyInstanceConfig;
import com.daemon.erp.legacy.context.LegacyRuntimeContext;
import com.daemon.erp.legacy.model.LegacyQueryResult;
import com.daemon.erp.legacy.model.LegacySite;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.GraphicsEnvironment;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 真实调用原生 admData.getSiteMstr 的只读兼容层测试。
 */
class LegacySiteQueryAdapterTest {

    @TempDir
    Path tempDir;

    private Path database;
    private LegacyRuntimeContext context;
    private NativeSiteQueryAdapter adapter;

    @BeforeEach
    void setUp() throws Exception {
        database = LegacyTestSupport.copyDatabase(tempDir);
        context = new LegacyRuntimeContext();
        context.initialize(new LegacyInstanceConfig(database));
        adapter = new NativeSiteQueryAdapter(context);
    }

    @AfterEach
    void tearDown() {
        context.close();
    }

    @Test
    void nativeQueryRunsHeadlessAndMapsToIndependentModel() {
        assertTrue(GraphicsEnvironment.isHeadless(), "测试必须在无图形界面环境执行");

        LegacyQueryResult<LegacySite> result = adapter.findSite("1000");

        assertEquals(LegacyQueryResult.Status.SUCCESS, result.status());
        assertTrue(result.isSuccess());
        LegacySite site = result.value();
        assertNotNull(site);
        assertEquals("1000", site.siteId());
        assertEquals("MFG Company", site.description());
        assertEquals("Dodge City", site.city());
        assertEquals("KS", site.state());
        assertEquals("USA", site.country());
    }

    @Test
    void unknownSiteReturnsNotFound() {
        LegacyQueryResult<LegacySite> result = adapter.findSite("NO-SUCH-SITE");

        assertEquals(LegacyQueryResult.Status.NOT_FOUND, result.status());
        assertEquals(null, result.value());
        assertTrue(result.message().contains("NO-SUCH-SITE"));
    }

    @Test
    void blankSiteIdIsRejectedWithoutNativeCall() {
        LegacyQueryResult<LegacySite> result = adapter.findSite("  ");

        assertEquals(LegacyQueryResult.Status.FAILURE, result.status());
        assertTrue(result.message().contains("不能为空"));
    }

    @Test
    void nativeSqlErrorIsReportedAsFailureResult() throws Exception {
        try (java.sql.Connection con = java.sql.DriverManager.getConnection(
                "jdbc:sqlite:" + database.toAbsolutePath().toString().replace('\\', '/'));
             java.sql.Statement st = con.createStatement()) {
            st.execute("drop table site_mstr");
        }

        LegacyQueryResult<LegacySite> result = adapter.findSite("1000");

        assertEquals(LegacyQueryResult.Status.FAILURE, result.status());
        assertFalse(result.message().isBlank(), "原生失败必须携带诊断信息");
    }
}
