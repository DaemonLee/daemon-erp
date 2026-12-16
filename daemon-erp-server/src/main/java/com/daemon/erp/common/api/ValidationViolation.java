package com.daemon.erp.common.api;

/**
 * 单个参数校验错误。只包含字段名和安全提示，不回传用户提交的原值。
 */
public record ValidationViolation(String field, String message) {

    public ValidationViolation {
        field = (field == null || field.isBlank()) ? "_global" : field;
        message = (message == null || message.isBlank()) ? "invalid value" : message;
    }
}
