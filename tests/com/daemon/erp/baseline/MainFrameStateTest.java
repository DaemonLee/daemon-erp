package com.daemon.erp.baseline;

import bsmf.MainFrame;
import org.apache.commons.dbcp2.BasicDataSource;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 验证 MainFrame 全局静态状态的保存、临时替换、资源关闭与完整恢复。
 */
class MainFrameStateTest {

    @Test
    void restoreClosesTemporaryDataSourceAndRestoresAllFields() throws Exception {
        MainFrameState original = MainFrameState.capture();
        BasicDataSource temporary = new BasicDataSource();
        try {
            MainFrame.ds = temporary;
            MainFrame.url = "jdbc:sqlite:";
            MainFrame.db = "/tmp/daemon-erp-state-test.db";
            MainFrame.user = "temp-user";
            MainFrame.pass = "temp-pass";
            MainFrame.remoteDB = true;
            MainFrame.isSSHConnected = true;

            original.restore();

            assertSame(original.dataSource(), MainFrame.ds, "ds 必须恢复为测试前对象");
            assertEquals(original.url(), MainFrame.url);
            assertEquals(original.db(), MainFrame.db);
            assertEquals(original.user(), MainFrame.user);
            assertEquals(original.pass(), MainFrame.pass);
            assertEquals(original.remoteDB(), MainFrame.remoteDB);
            assertEquals(original.sshConnected(), MainFrame.isSSHConnected);
            assertTrue(temporary.isClosed(), "临时数据源必须被关闭");
        } finally {
            original.restore();
        }
    }
}
