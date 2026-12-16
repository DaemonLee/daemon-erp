package com.daemon.erp.datasource;

/**
 * 本轮支持的 ERP 数据库类型。仅允许单一类型，不做动态切换。
 */
public enum ErpDataSourceType {
    SQLITE,
    MYSQL
}
