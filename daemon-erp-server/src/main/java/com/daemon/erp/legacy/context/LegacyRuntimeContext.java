package com.daemon.erp.legacy.context;

import bsmf.MainFrame;
import org.apache.commons.dbcp2.BasicDataSource;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.MissingResourceException;
import java.util.Objects;
import java.util.ResourceBundle;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 单一原生实例运行上下文。
 *
 * 原生业务方法通过 bsmf.MainFrame 静态字段获取连接参数。本类在每次调用期间设置这些字段，
 * 调用结束后（包括异常）恢复调用前的值，并用进程内全局锁串行化所有原生调用。
 * 本轮不支持多租户或多实例切换。
 */
public final class LegacyRuntimeContext implements AutoCloseable {

    private static final ReentrantLock NATIVE_GUARD = new ReentrantLock(true);
    private static final ResourceBundle MESSAGE_TAGS = loadMessageTags();
    private static LegacyRuntimeContext activeContext;

    private boolean initialized;
    private LegacyInstanceConfig config;

    /**
     * 初始化单一原生上下文。已有活动上下文时拒绝。
     */
    public void initialize(LegacyInstanceConfig instanceConfig) {
        Objects.requireNonNull(instanceConfig, "instanceConfig");
        NATIVE_GUARD.lock();
        try {
            if (activeContext != null) {
                throw new IllegalStateException(activeContext == this
                        ? "原生运行上下文已初始化"
                        : "仅支持单一原生运行上下文，已有其他上下文处于活动状态");
            }
            instanceConfig.validate();
            this.config = instanceConfig;
            this.initialized = true;
            activeContext = this;
        } finally {
            NATIVE_GUARD.unlock();
        }
    }

    public boolean isInitialized() {
        NATIVE_GUARD.lock();
        try {
            return initialized && activeContext == this;
        } finally {
            NATIVE_GUARD.unlock();
        }
    }

    /**
     * 在受保护的上下文内执行原生调用。未初始化时抛出 LegacyContextNotInitializedException。
     * 调用期间串行执行；无论成功或异常，MainFrame 静态字段都会恢复。
     */
    public <T> T call(NativeCall<T> action) {
        Objects.requireNonNull(action, "action");
        NATIVE_GUARD.lock();
        try {
            if (!initialized || activeContext != this) {
                throw new LegacyContextNotInitializedException("原生运行上下文未初始化，拒绝执行原生业务调用");
            }
            Snapshot previous = Snapshot.capture();
            try {
                install(config);
                return action.invoke();
            } finally {
                previous.restore();
            }
        } finally {
            NATIVE_GUARD.unlock();
        }
    }

    @Override
    public void close() {
        NATIVE_GUARD.lock();
        try {
            if (activeContext == this) {
                activeContext = null;
                initialized = false;
                config = null;
            }
        } finally {
            NATIVE_GUARD.unlock();
        }
    }

    private static void install(LegacyInstanceConfig instanceConfig) {
        Path database;
        try {
            database = instanceConfig.resolvedDatabaseFile();
        } catch (IOException e) {
            throw new LegacyInvocationException("原生数据库文件不可用", e);
        }
        MainFrame.ds = null;
        MainFrame.url = "jdbc:sqlite:";
        MainFrame.db = database.toString().replace('\\', '/');
        MainFrame.user = "";
        MainFrame.pass = "";
        MainFrame.remoteDB = false;
        MainFrame.isSSHConnected = false;
        MainFrame.tags = MESSAGE_TAGS;
    }

    private static ResourceBundle loadMessageTags() {
        try {
            return ResourceBundle.getBundle("resources.bs", Locale.ENGLISH);
        } catch (MissingResourceException e) {
            return null;
        }
    }

    @FunctionalInterface
    public interface NativeCall<T> {
        T invoke();
    }

    private record Snapshot(BasicDataSource dataSource, String url, String db, String user,
                            String pass, boolean remoteDB, boolean sshConnected, ResourceBundle tags) {

        static Snapshot capture() {
            return new Snapshot(MainFrame.ds, MainFrame.url, MainFrame.db, MainFrame.user,
                    MainFrame.pass, MainFrame.remoteDB, MainFrame.isSSHConnected, MainFrame.tags);
        }

        void restore() {
            MainFrame.ds = dataSource;
            MainFrame.url = url;
            MainFrame.db = db;
            MainFrame.user = user;
            MainFrame.pass = pass;
            MainFrame.remoteDB = remoteDB;
            MainFrame.isSSHConnected = sshConnected;
            MainFrame.tags = tags;
        }
    }
}
