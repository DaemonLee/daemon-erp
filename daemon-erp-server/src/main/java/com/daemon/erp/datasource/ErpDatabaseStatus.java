package com.daemon.erp.datasource;

/**
 * ERP 数据库连接状态。仅用于内部状态、日志和测试，不新增对外管理接口。
 */
public final class ErpDatabaseStatus {

    public enum State {
        DISABLED,
        CONFIGURATION_ERROR,
        CONNECTION_FAILED,
        CONNECTED,
        RUNTIME_ERROR,
        CLOSED
    }

    private volatile State state = State.DISABLED;
    private volatile String detail = "";

    public State state() {
        return state;
    }

    public String detail() {
        return detail;
    }

    public String summary() {
        return detail.isBlank() ? state.name() : state.name() + " - " + detail;
    }

    void markConfigurationError(String message) {
        this.detail = safe(message);
        this.state = State.CONFIGURATION_ERROR;
    }

    void markConnectionFailed(String message) {
        this.detail = safe(message);
        this.state = State.CONNECTION_FAILED;
    }

    void markConnected() {
        this.detail = "";
        this.state = State.CONNECTED;
    }

    void markRuntimeError(String message) {
        this.detail = safe(message);
        this.state = State.RUNTIME_ERROR;
    }

    void markClosed() {
        this.detail = "";
        this.state = State.CLOSED;
    }

    private static String safe(String message) {
        if (message == null || message.isBlank()) {
            return "";
        }
        // 状态信息不得包含口令或完整连接串；调用方传入的都是固定诊断文本。
        return message;
    }
}
