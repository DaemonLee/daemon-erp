package com.daemon.erp.baseline;

import bsmf.MainFrame;
import com.blueseer.adm.admData;
import com.blueseer.eng.engData;
import com.blueseer.inv.invData;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

import java.nio.file.Path;
import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 原生业务兼容测试：直接调用现有 com.blueseer 业务方法，验证主数据查询与登录初始化数据。
 *
 * 通过把 MainFrame 的静态连接参数指向临时数据库副本来避免依赖 GUI 和开发实例。
 * 该类依赖 MainFrame 全局静态状态，显式声明为同线程执行，避免与其他测试相互污染。
 */
@Execution(ExecutionMode.SAME_THREAD)
class NativeBusinessCompatTest {

    @TempDir
    static Path tempDir;

    private static MainFrameState originalState;

    @BeforeAll
    static void setUp() throws Exception {
        Path db = TestSupport.copyTemplateDb(tempDir, "en");
        originalState = MainFrameState.capture();
        try {
            originalState.installSqlite(db);
        } catch (RuntimeException e) {
            originalState.restore();
            throw e;
        }
    }

    @AfterAll
    static void tearDown() {
        if (originalState == null) {
            return;
        }
        originalState.restore();
        assertEquals(originalState.url(), MainFrame.url, "测试后必须恢复 MainFrame.url");
        assertEquals(originalState.db(), MainFrame.db, "测试后必须恢复 MainFrame.db");
        assertEquals(originalState.user(), MainFrame.user, "测试后必须恢复 MainFrame.user");
        assertEquals(originalState.pass(), MainFrame.pass, "测试后必须恢复 MainFrame.pass");
        assertEquals(originalState.remoteDB(), MainFrame.remoteDB, "测试后必须恢复 MainFrame.remoteDB");
        assertEquals(originalState.sshConnected(), MainFrame.isSSHConnected,
                "测试后必须恢复 MainFrame.isSSHConnected");
        assertTrue(MainFrame.ds == originalState.dataSource(), "测试后必须恢复 MainFrame.ds");
    }

    @Test
    void adminUserCanBeReadThroughAdmData() {
        admData.user_mstr user = admData.getUserMstr(new String[]{"admin"});
        assertNotNull(user);
        assertEquals("0", user.m()[0], "getUserMstr 应返回成功状态位");
        assertEquals("admin", user.user_id());
        assertEquals("1000", user.user_site());
        assertTrue(user.user_allowedsites() != null && !user.user_allowedsites().isBlank());
    }

    @Test
    void siteMasterCanBeReadThroughAdmData() {
        admData.site_mstr site = admData.getSiteMstr(new String[]{"1000"});
        assertNotNull(site);
        assertEquals("0", site.m()[0]);
        assertEquals("1000", site.site_site());
        assertTrue(site.site_desc() != null);
    }

    @Test
    void controlVersionRecordsUpstreamCompatibility() {
        admData.ov_ctrl ctrl = admData.getOVCtrl();
        assertNotNull(ctrl);
        assertEquals("0", ctrl.m()[0]);
        assertEquals("7.0", ctrl.ov_version(),
                "ov_ctrl.ov_version 是 BlueSeer 上游兼容版本，不应与 DaemonERP 工程版本混淆");
    }

    @Test
    void warehouseMasterCanBeReadThroughInvData() {
        invData.wh_mstr wh = invData.getWareHouseMstr(new String[]{"MAIN"});
        assertNotNull(wh);
        assertEquals("0", wh.m()[0]);
        assertEquals("MAIN", wh.wh_id());
        assertEquals("DEFAULT WAREHOUSE", wh.wh_name());
    }

    @Test
    void workCenterMasterCanBeReadThroughInvData() {
        invData.wc_mstr wc = invData.getWorkCenterMstr(new String[]{"default"});
        assertNotNull(wc);
        assertEquals("0", wc.m()[0]);
        assertEquals("default", wc.wc_cell());
        assertTrue(wc.wc_desc() != null && !wc.wc_desc().isBlank());
    }

    @Test
    void itemQueryReturnsNoRecordStatusForUnknownItem() {
        invData.item_mstr item = invData.getItemMstr(new String[]{"NO-SUCH-ITEM"});
        assertNotNull(item);
        assertEquals("1", item.m()[0], "不存在的物料应返回错误状态位，而不是抛出异常");
    }

    @Test
    void ecnQueryReturnsNoRecordStatusForUnknownEcn() {
        engData.ecn_mstr ecn = engData.getECNMstr(new String[]{"999999"});
        assertNotNull(ecn);
        assertEquals("1", ecn.m()[0], "不存在的工程变更应返回错误状态位");
    }

    @Test
    void loginInitializationReturnsMenusAndPermissions() {
        ArrayList<String[]> init = admData.getLoginInit("admin");
        assertNotNull(init);
        long menus = init.stream().filter(row -> row.length > 1 && "menusforuser".equals(row[0])).count();
        long perms = init.stream().filter(row -> row.length > 1 && "perms".equals(row[0])).count();
        long version = init.stream().filter(row -> row.length > 1 && "version".equals(row[0])).count();

        assertTrue(menus > 0, "登录初始化应返回用户菜单");
        assertTrue(perms > 0, "登录初始化应返回用户权限");
        assertEquals(1, version, "登录初始化应返回数据库兼容版本");
    }
}
