package com.daemon.erp.common.api;

import java.util.Objects;

/**
 * 统一 API 响应。成功和失败使用同一外层结构，data 可为业务数据、校验错误或 null。
 */
public record ApiResponse<T>(ErrorCode code, String message, T data) {

    public ApiResponse {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(message, "message");
    }

    public static <T> ApiResponse<T> success(T data) {
        return new ApiResponse<>(ErrorCode.SUCCESS, ErrorCode.SUCCESS.defaultMessage(), data);
    }

    public static ApiResponse<Void> success() {
        return new ApiResponse<>(ErrorCode.SUCCESS, ErrorCode.SUCCESS.defaultMessage(), null);
    }

    public static <T> ApiResponse<T> failure(ErrorCode code) {
        return failure(code, null);
    }

    public static <T> ApiResponse<T> failure(ErrorCode code, T data) {
        Objects.requireNonNull(code, "code");
        if (code == ErrorCode.SUCCESS) {
            throw new IllegalArgumentException("失败响应不能使用 SUCCESS 错误码");
        }
        return new ApiResponse<>(code, code.defaultMessage(), data);
    }
}
