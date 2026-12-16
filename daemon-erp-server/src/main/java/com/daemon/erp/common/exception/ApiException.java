package com.daemon.erp.common.exception;

import com.daemon.erp.common.api.ErrorCode;

import java.util.Objects;

/**
 * 业务异常。只携带稳定错误码和可选的安全数据，不携带面向客户端的自由文本。
 */
public class ApiException extends RuntimeException {

    private final ErrorCode errorCode;
    private final Object data;

    public ApiException(ErrorCode errorCode) {
        this(errorCode, null);
    }

    public ApiException(ErrorCode errorCode, Object data) {
        super(Objects.requireNonNull(errorCode, "errorCode").name());
        if (errorCode == ErrorCode.SUCCESS) {
            throw new IllegalArgumentException("业务异常不能使用 SUCCESS 错误码");
        }
        this.errorCode = errorCode;
        this.data = data;
    }

    public ErrorCode errorCode() {
        return errorCode;
    }

    public Object data() {
        return data;
    }
}
