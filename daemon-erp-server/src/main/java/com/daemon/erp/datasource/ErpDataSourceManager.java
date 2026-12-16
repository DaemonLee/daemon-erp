package com.daemon.erp.datasource;

import com.daemon.erp.dev.DevInstanceManager;
import com.daemon.erp.legacy.context.LegacyRuntimeContext;
import org.apache.commons.dbcp2.BasicDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * ERP 数据源生命周期管理。
 *
 * 原生 MainFrame.ds 的类型是 DBCP2 BasicDataSource，因此 SQLite 与 MySQL 统一使用 DBCP2。
 * 连接池由本类创建和关闭；LegacyRuntimeContext 只在校验后的调用期间把连接池交给原生代码。
 */
public final class ErpDataSourceManager implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(ErpDataSourceManager.class);

    private static final String SQLITE_HEADER = "SQLite format 3\u0000";
    private static final String MARKER_FILE = ".daemon-erp-instance";

    private static final List<String> REQUIRED_TABLES = List.of(
            "user_mstr", "menu_mstr", "menu_tree", "perm_mstr",
            "site_mstr", "item_mstr", "ov_ctrl");

    private final ErpDataSourceProperties properties;
    private final ErpDatabaseStatus status;
    private final BasicDataSource dataSource;
    private final LegacyRuntimeContext context;
    private final DevInstanceManager.InstanceLock instanceLock;
    private volatile boolean closed;

    public static ErpDataSourceManager start(ErpDataSourceProperties properties, ErpDatabaseStatus status) {
        return new ErpDataSourceManager(properties, status);
    }

    private ErpDataSourceManager(ErpDataSourceProperties properties, ErpDatabaseStatus status) {
        this.properties = Objects.requireNonNull(properties, "properties");
        this.status = Objects.requireNonNull(status, "status");

        BasicDataSource createdDataSource = null;
        DevInstanceManager.InstanceLock acquiredLock = null;
        LegacyRuntimeContext createdContext = new LegacyRuntimeContext();
        boolean success = false;
        try {
            try {
                properties.validate();
            } catch (IllegalArgumentException e) {
                status.markConfigurationError(e.getMessage());
                throw new ErpDataSourceException("ERP 数据源配置错误: " + e.getMessage(), e);
            }

            if (properties.getType() == ErpDataSourceType.SQLITE) {
                Path database;
                try {
                    database = validateSqliteFile(properties.getSqlite().getPath());
                } catch (ErpDataSourceException e) {
                    status.markConfigurationError(e.getMessage());
                    throw e;
                }
                acquiredLock = acquireInstanceLock(database);
            }

            createdDataSource = createDataSource(properties, status);
            try {
                verifyDatabase(createdDataSource);
            } catch (ErpDataSourceException e) {
                status.markConnectionFailed("数据库连接或必要表校验失败");
                throw e;
            }
            try {
                createdContext.initialize(createdDataSource);
            } catch (RuntimeException e) {
                status.markConfigurationError("原生运行上下文初始化失败");
                throw new ErpDataSourceException("原生运行上下文初始化失败", e);
            }

            success = true;
        } catch (ErpDataSourceException e) {
            if (status.state() == ErpDatabaseStatus.State.DISABLED) {
                status.markConfigurationError("ERP 数据源启动失败");
            }
            throw e;
        } catch (RuntimeException e) {
            status.markConnectionFailed("ERP 数据源启动失败");
            throw new ErpDataSourceException("ERP 数据源启动失败", e);
        } finally {
            if (!success) {
                closeQuietly(createdContext);
                closeQuietly(createdDataSource);
                closeQuietly(acquiredLock);
            }
        }

        this.dataSource = createdDataSource;
        this.context = createdContext;
        this.instanceLock = acquiredLock;
        status.markConnected();
        log.info("ERP 数据源已启用: type={}, poolMax={}, connectTimeout={}",
                properties.getType(), properties.getPool().getMaxSize(), properties.getConnectTimeout());
    }

    public LegacyRuntimeContext context() {
        return context;
    }

    public ErpDatabaseStatus status() {
        return status;
    }

    public ErpDataSourceType type() {
        return properties.getType();
    }

    /**
     * 供状态检查及测试使用。连接由调用方关闭并归还连接池。
     */
    public Connection getConnection() throws SQLException {
        if (closed) {
            throw new SQLException("ERP 数据源已关闭");
        }
        return dataSource.getConnection();
    }

    public int activeConnections() {
        return dataSource.getNumActive();
    }

    public int idleConnections() {
        return dataSource.getNumIdle();
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        try {
            context.close();
        } finally {
            try {
                dataSource.close();
            } catch (SQLException e) {
                log.warn("关闭 ERP 数据源时发生异常: {}", e.getSQLState());
            } finally {
                if (instanceLock != null) {
                    instanceLock.close();
                }
                status.markClosed();
                log.info("ERP 数据源已关闭");
            }
        }
    }

    static BasicDataSource createDataSource(ErpDataSourceProperties properties, ErpDatabaseStatus status) {
        StatusAwareBasicDataSource dataSource = new StatusAwareBasicDataSource(status);
        ErpDataSourceProperties.Pool pool = properties.getPool();
        long maxWaitMillis = pool.getMaxWait().toMillis();
        long connectTimeoutMillis = properties.getConnectTimeout().toMillis();

        dataSource.setMaxTotal(pool.getMaxSize());
        dataSource.setMinIdle(pool.getMinIdle());
        dataSource.setMaxWaitMillis(maxWaitMillis);
        dataSource.setValidationQuery("SELECT 1");
        dataSource.setValidationQueryTimeout((int) Math.max(1, properties.getConnectTimeout().toSeconds()));
        dataSource.setTestOnBorrow(true);
        dataSource.setTestWhileIdle(true);
        dataSource.setTimeBetweenEvictionRunsMillis(60_000L);
        dataSource.setMinEvictableIdleTimeMillis(300_000L);
        dataSource.setDefaultAutoCommit(true);
        dataSource.setPoolPreparedStatements(false);

        if (properties.getType() == ErpDataSourceType.SQLITE) {
            dataSource.setDriverClassName("org.sqlite.JDBC");
            dataSource.setUrl(sqliteUrl(properties.getSqlite().getPath()));
            dataSource.setUsername("");
            dataSource.setPassword("");
            long busyMillis = properties.getSqlite().getBusyTimeout().toMillis();
            dataSource.setConnectionInitSqls(List.of("PRAGMA busy_timeout=" + busyMillis));
        } else {
            dataSource.setDriverClassName("com.mysql.cj.jdbc.Driver");
            dataSource.setUrl(properties.getMysql().getUrl());
            dataSource.setUsername(properties.getMysql().getUsername());
            dataSource.setPassword(properties.getMysql().getPassword());
            dataSource.setConnectionProperties(
                    "connectTimeout=" + connectTimeoutMillis + ";socketTimeout=" + connectTimeoutMillis);
        }
        return dataSource;
    }

    static Path validateSqliteFile(String configuredPath) {
        Path database;
        try {
            database = Paths.get(configuredPath).toAbsolutePath().normalize();
        } catch (RuntimeException e) {
            throw new ErpDataSourceException("SQLite 数据库路径无效", e);
        }
        if (!Files.isRegularFile(database)) {
            throw new ErpDataSourceException("SQLite 数据库文件不存在或不是普通文件");
        }
        if (!Files.isReadable(database)) {
            throw new ErpDataSourceException("SQLite 数据库文件不可读");
        }
        byte[] header = new byte[16];
        try (InputStream in = Files.newInputStream(database)) {
            int read = in.read(header);
            if (read != 16 || !SQLITE_HEADER.equals(new String(header, StandardCharsets.ISO_8859_1))) {
                throw new ErpDataSourceException("SQLite 数据库文件无效");
            }
        } catch (IOException e) {
            throw new ErpDataSourceException("SQLite 数据库文件无法读取", e);
        }
        return database;
    }

    private static String sqliteUrl(String configuredPath) {
        Path database = Paths.get(configuredPath).toAbsolutePath().normalize();
        return "jdbc:sqlite:" + database.toString().replace('\\', '/');
    }

    private DevInstanceManager.InstanceLock acquireInstanceLock(Path database) {
        Path instance = findInstanceDirectory(database);
        if (instance == null) {
            return null;
        }
        String configuredRoot = System.getProperty("daemon.erp.root");
        if (configuredRoot == null || configuredRoot.isBlank()) {
            Path devDirectory = instance.getParent();
            if (devDirectory != null && "dev".equals(String.valueOf(devDirectory.getFileName()))
                    && devDirectory.getParent() != null) {
                System.setProperty("daemon.erp.root", devDirectory.getParent().toString());
            }
        }
        try {
            DevInstanceManager.InstanceLock lock = DevInstanceManager.tryAcquireLock(instance);
            if (!lock.held()) {
                lock.close();
                status.markConfigurationError("开发实例正在被其他进程使用");
                throw new ErpDataSourceException("开发实例正在被其他进程使用，拒绝启动 ERP 数据源");
            }
            return lock;
        } catch (IOException e) {
            status.markConfigurationError("无法获取开发实例运行锁");
            throw new ErpDataSourceException("无法获取开发实例运行锁", e);
        }
    }

    private static Path findInstanceDirectory(Path database) {
        Path current = database.getParent();
        for (int depth = 0; current != null && depth < 8; depth++) {
            if (Files.isRegularFile(current.resolve(MARKER_FILE))) {
                return current;
            }
            current = current.getParent();
        }
        return null;
    }

    private static void verifyDatabase(BasicDataSource dataSource) {
        List<String> missingTables = new ArrayList<>();
        try (Connection connection = dataSource.getConnection()) {
            try (Statement statement = connection.createStatement();
                 ResultSet result = statement.executeQuery("SELECT 1")) {
                if (!result.next()) {
                    throw new SQLException("数据库连接验证未返回结果");
                }
            }
            for (String table : REQUIRED_TABLES) {
                try (Statement statement = connection.createStatement();
                     ResultSet ignored = statement.executeQuery(
                             "SELECT 1 FROM " + table + " WHERE 1 = 0")) {
                    // 仅验证表存在，不读取业务数据
                } catch (SQLException e) {
                    missingTables.add(table);
                }
            }
        } catch (SQLException e) {
            throw new ErpDataSourceException("数据库连接验证失败" + sqlState(e), e);
        }
        if (!missingTables.isEmpty()) {
            throw new ErpDataSourceException("数据库缺少必要表，拒绝启动: " + missingTables);
        }
    }

    private static String sqlState(SQLException e) {
        String state = e.getSQLState();
        return (state == null || state.isBlank()) ? "" : "（SQLState=" + state + "）";
    }

    private static void closeQuietly(AutoCloseable closeable) {
        if (closeable == null) {
            return;
        }
        try {
            closeable.close();
        } catch (Exception ignored) {
            // 启动失败清理阶段不再覆盖原始异常
        }
    }

    private static final class StatusAwareBasicDataSource extends BasicDataSource {

        private final ErpDatabaseStatus status;

        private StatusAwareBasicDataSource(ErpDatabaseStatus status) {
            this.status = status;
        }

        @Override
        public Connection getConnection() throws SQLException {
            try {
                Connection connection = super.getConnection();
                status.markConnected();
                return connection;
            } catch (SQLException e) {
                status.markRuntimeError("数据库连接异常"
                        + (e.getSQLState() == null ? "" : "（SQLState=" + e.getSQLState() + "）"));
                throw e;
            }
        }
    }
}
