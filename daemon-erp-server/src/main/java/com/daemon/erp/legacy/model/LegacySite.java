package com.daemon.erp.legacy.model;

/**
 * 兼容层对外的站点（工厂组织）只读模型，不暴露原生 admData.site_mstr 结构。
 */
public record LegacySite(
        String siteId,
        String description,
        String city,
        String state,
        String country,
        String phone,
        String website) {
}
