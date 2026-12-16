package com.daemon.erp.datasource;

/**
 * ERP 数据源配置或连接失败。启动阶段抛出时由 Spring Boot 终止启动，不做静默降级。
 */
public class ErpDataSourceException extends RuntimeException {

    public ErpDataSourceException(String message) {
        super(message);
    }

    public ErpDataSourceException(String message, Throwable cause) {
        super(message, cause);
    }
}
