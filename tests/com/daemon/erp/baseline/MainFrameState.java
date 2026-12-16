package com.daemon.erp.baseline;

import bsmf.MainFrame;
import org.apache.commons.dbcp2.BasicDataSource;

import java.nio.file.Path;
import java.sql.SQLException;

/**
 * 保存和恢复原生业务测试会修改的 MainFrame 全局静态状态。
 * 测试只能通过该类改动连接参数，确保异常时也能完整恢复并关闭临时数据源。
 */
final class MainFrameState {

    private final String url;
    private final String db;
    private final String user;
    private final String pass;
    private final boolean remoteDB;
    private final boolean sshConnected;
    private final BasicDataSource dataSource;

    private MainFrameState(String url, String db, String user, String pass,
                           boolean remoteDB, boolean sshConnected, BasicDataSource dataSource) {
        this.url = url;
        this.db = db;
        this.user = user;
        this.pass = pass;
        this.remoteDB = remoteDB;
        this.sshConnected = sshConnected;
        this.dataSource = dataSource;
    }

    static MainFrameState capture() {
        return new MainFrameState(MainFrame.url, MainFrame.db, MainFrame.user, MainFrame.pass,
                MainFrame.remoteDB, MainFrame.isSSHConnected, MainFrame.ds);
    }

    void installSqlite(Path dbFile) {
        MainFrame.ds = null;
        MainFrame.url = "jdbc:sqlite:";
        MainFrame.db = dbFile.toAbsolutePath().toString().replace('\\', '/');
        MainFrame.user = "";
        MainFrame.pass = "";
        MainFrame.remoteDB = false;
        MainFrame.isSSHConnected = false;
    }

    /**
     * 关闭测试期间创建的临时数据源，并恢复全部被修改的静态字段。
     */
    void restore() {
        try {
            if (MainFrame.ds != null && MainFrame.ds != dataSource) {
                MainFrame.ds.close();
            }
        } catch (SQLException ignored) {
            // 数据源关闭失败不应阻止状态恢复
        } finally {
            MainFrame.ds = dataSource;
            MainFrame.url = url;
            MainFrame.db = db;
            MainFrame.user = user;
            MainFrame.pass = pass;
            MainFrame.remoteDB = remoteDB;
            MainFrame.isSSHConnected = sshConnected;
        }
    }

    String url() {
        return url;
    }

    String db() {
        return db;
    }

    String user() {
        return user;
    }

    String pass() {
        return pass;
    }

    boolean remoteDB() {
        return remoteDB;
    }

    boolean sshConnected() {
        return sshConnected;
    }

    BasicDataSource dataSource() {
        return dataSource;
    }
}
