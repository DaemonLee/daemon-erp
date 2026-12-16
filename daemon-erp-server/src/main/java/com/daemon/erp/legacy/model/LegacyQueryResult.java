package com.daemon.erp.legacy.model;

import java.util.Objects;

/**
 * 原生只读查询结果，统一区分成功、无结果和业务失败。
 */
public record LegacyQueryResult<T>(Status status, T value, String message) {

    public enum Status {
        SUCCESS,
        NOT_FOUND,
        FAILURE
    }

    public LegacyQueryResult {
        Objects.requireNonNull(status, "status");
        if (status == Status.SUCCESS && value == null) {
            throw new IllegalArgumentException("成功结果必须包含数据");
        }
    }

    public static <T> LegacyQueryResult<T> success(T value) {
        return new LegacyQueryResult<>(Status.SUCCESS, value, "");
    }

    public static <T> LegacyQueryResult<T> notFound(String siteId) {
        return new LegacyQueryResult<>(Status.NOT_FOUND, null, "未找到站点: " + siteId);
    }

    public static <T> LegacyQueryResult<T> failure(String message) {
        return new LegacyQueryResult<>(Status.FAILURE, null,
                (message == null || message.isBlank()) ? "原生业务调用失败" : message);
    }

    public boolean isSuccess() {
        return status == Status.SUCCESS;
    }
}
