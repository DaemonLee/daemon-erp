package com.daemon.erp.datasource;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * ERP 数据源配置。默认不启用，保证服务在没有数据库时仍可启动。
 */
@ConfigurationProperties(prefix = "daemon.erp.datasource")
public class ErpDataSourceProperties {

    private boolean enabled;
    private ErpDataSourceType type = ErpDataSourceType.SQLITE;
    private Duration connectTimeout = Duration.ofSeconds(5);
    private Sqlite sqlite = new Sqlite();
    private Mysql mysql = new Mysql();
    private Pool pool = new Pool();

    /**
     * 手动校验，避免为配置校验引入额外依赖。错误信息只包含属性名，不包含属性值。
     */
    public void validate() {
        if (!enabled) {
            return;
        }
        if (type == null) {
            throw new IllegalArgumentException("daemon.erp.datasource.type 不能为空");
        }
        if (connectTimeout == null || connectTimeout.isZero() || connectTimeout.isNegative()) {
            throw new IllegalArgumentException("daemon.erp.datasource.connect-timeout 必须大于 0");
        }
        if (pool == null) {
            throw new IllegalArgumentException("daemon.erp.datasource.pool 不能为空");
        }
        if (pool.maxSize < 1) {
            throw new IllegalArgumentException("daemon.erp.datasource.pool.max-size 必须大于 0");
        }
        if (pool.minIdle < 0 || pool.minIdle > pool.maxSize) {
            throw new IllegalArgumentException(
                    "daemon.erp.datasource.pool.min-idle 必须在 0 到 max-size 之间");
        }
        if (pool.maxWait == null || pool.maxWait.isZero() || pool.maxWait.isNegative()) {
            throw new IllegalArgumentException("daemon.erp.datasource.pool.max-wait 必须大于 0");
        }
        if (type == ErpDataSourceType.SQLITE) {
            if (sqlite == null || isBlank(sqlite.path)) {
                throw new IllegalArgumentException(
                        "启用 SQLite 时必须配置 daemon.erp.datasource.sqlite.path");
            }
            if (sqlite.busyTimeout == null || sqlite.busyTimeout.isNegative()) {
                throw new IllegalArgumentException(
                        "daemon.erp.datasource.sqlite.busy-timeout 不能为负数");
            }
        } else {
            if (mysql == null || isBlank(mysql.url) || !mysql.url.startsWith("jdbc:mysql://")) {
                throw new IllegalArgumentException(
                        "启用 MySQL 时必须配置以 jdbc:mysql:// 开头的 daemon.erp.datasource.mysql.url");
            }
            if (isBlank(mysql.username)) {
                throw new IllegalArgumentException(
                        "启用 MySQL 时必须配置 daemon.erp.datasource.mysql.username");
            }
            if (isBlank(mysql.password)) {
                throw new IllegalArgumentException(
                        "启用 MySQL 时必须配置 daemon.erp.datasource.mysql.password");
            }
        }
    }

    /**
     * 供日志或测试使用的安全摘要，不包含 URL、路径、用户名或口令。
     */
    public String sanitizedDescription() {
        return "enabled=" + enabled + ", type=" + type + ", poolMax=" + pool.maxSize;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public ErpDataSourceType getType() {
        return type;
    }

    public void setType(ErpDataSourceType type) {
        this.type = type;
    }

    public Duration getConnectTimeout() {
        return connectTimeout;
    }

    public void setConnectTimeout(Duration connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public Sqlite getSqlite() {
        return sqlite;
    }

    public void setSqlite(Sqlite sqlite) {
        this.sqlite = sqlite;
    }

    public Mysql getMysql() {
        return mysql;
    }

    public void setMysql(Mysql mysql) {
        this.mysql = mysql;
    }

    public Pool getPool() {
        return pool;
    }

    public void setPool(Pool pool) {
        this.pool = pool;
    }

    public static class Sqlite {
        private String path = "";
        private Duration busyTimeout = Duration.ofSeconds(5);

        public String getPath() {
            return path;
        }

        public void setPath(String path) {
            this.path = path;
        }

        public Duration getBusyTimeout() {
            return busyTimeout;
        }

        public void setBusyTimeout(Duration busyTimeout) {
            this.busyTimeout = busyTimeout;
        }
    }

    public static class Mysql {
        private String url = "";
        private String username = "";
        private String password = "";

        public String getUrl() {
            return url;
        }

        public void setUrl(String url) {
            this.url = url;
        }

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }
    }

    public static class Pool {
        private int maxSize = 5;
        private int minIdle = 1;
        private Duration maxWait = Duration.ofSeconds(5);

        public int getMaxSize() {
            return maxSize;
        }

        public void setMaxSize(int maxSize) {
            this.maxSize = maxSize;
        }

        public int getMinIdle() {
            return minIdle;
        }

        public void setMinIdle(int minIdle) {
            this.minIdle = minIdle;
        }

        public Duration getMaxWait() {
            return maxWait;
        }

        public void setMaxWait(Duration maxWait) {
            this.maxWait = maxWait;
        }
    }
}
