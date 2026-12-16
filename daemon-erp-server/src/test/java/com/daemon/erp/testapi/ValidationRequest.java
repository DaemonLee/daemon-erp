package com.daemon.erp.testapi;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 测试专用请求 DTO，覆盖必填、长度、范围、正则、嵌套对象和敏感字段。
 */
public record ValidationRequest(
        @NotBlank @Size(max = 10) String name,
        @NotNull @Min(1) @Max(100) Integer quantity,
        @Pattern(regexp = "[A-Z]{2}-\\d{3}") String code,
        @Valid Nested nested,
        @Size(min = 12) String password) {

    public record Nested(@NotBlank String value) {
    }
}
