package com.daemon.erp.legacy.context;

/**
 * 未初始化原生运行上下文时拒绝执行原生业务调用。
 */
public class LegacyContextNotInitializedException extends IllegalStateException {

    public LegacyContextNotInitializedException(String message) {
        super(message);
    }
}
