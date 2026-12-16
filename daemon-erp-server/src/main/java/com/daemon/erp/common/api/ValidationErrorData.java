package com.daemon.erp.common.api;

import java.util.List;

/**
 * 参数校验失败时放入 ApiResponse.data 的结构，便于后续前端逐字段展示。
 */
public record ValidationErrorData(List<ValidationViolation> violations) {

    public ValidationErrorData {
        violations = violations == null ? List.of() : List.copyOf(violations);
    }
}
