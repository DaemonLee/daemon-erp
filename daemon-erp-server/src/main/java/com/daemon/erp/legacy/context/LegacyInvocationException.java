package com.daemon.erp.legacy.context;

/**
 * 原生业务方法执行过程中的非业务异常（无法归类为原生失败状态时使用）。
 */
public class LegacyInvocationException extends RuntimeException {

    public LegacyInvocationException(String message, Throwable cause) {
        super(message, cause);
    }
}
