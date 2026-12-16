package com.daemon.erp.common.api;

import org.springframework.http.HttpStatus;

/**
 * 稳定、可供客户端识别的 API 错误码。错误码与 HTTP 状态码分离。
 */
public enum ErrorCode {

    SUCCESS(HttpStatus.OK, "Success"),
    INVALID_ARGUMENT(HttpStatus.BAD_REQUEST, "Invalid request parameters"),
    MALFORMED_REQUEST(HttpStatus.BAD_REQUEST, "Malformed request"),
    RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, "Resource not found"),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "HTTP method not allowed"),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Unsupported media type"),
    BUSINESS_CONFLICT(HttpStatus.CONFLICT, "Business conflict"),
    DATASOURCE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "Data source unavailable"),
    LEGACY_OPERATION_FAILED(HttpStatus.INTERNAL_SERVER_ERROR, "Legacy operation failed"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Internal server error");

    private final HttpStatus status;
    private final String defaultMessage;

    ErrorCode(HttpStatus status, String defaultMessage) {
        this.status = status;
        this.defaultMessage = defaultMessage;
    }

    public HttpStatus status() {
        return status;
    }

    public String defaultMessage() {
        return defaultMessage;
    }
}
