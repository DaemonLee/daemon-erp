package com.daemon.erp.common.api;

import com.daemon.erp.common.exception.ApiException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 统一响应与错误码契约单元测试。
 */
class ApiCommonTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void errorCodesHaveStableNamesAndHttpStatuses() {
        Map<ErrorCode, Integer> expected = Map.ofEntries(
                Map.entry(ErrorCode.SUCCESS, 200),
                Map.entry(ErrorCode.INVALID_ARGUMENT, 400),
                Map.entry(ErrorCode.MALFORMED_REQUEST, 400),
                Map.entry(ErrorCode.RESOURCE_NOT_FOUND, 404),
                Map.entry(ErrorCode.METHOD_NOT_ALLOWED, 405),
                Map.entry(ErrorCode.UNSUPPORTED_MEDIA_TYPE, 415),
                Map.entry(ErrorCode.BUSINESS_CONFLICT, 409),
                Map.entry(ErrorCode.DATASOURCE_UNAVAILABLE, 503),
                Map.entry(ErrorCode.LEGACY_OPERATION_FAILED, 500),
                Map.entry(ErrorCode.INTERNAL_ERROR, 500));

        assertEquals(expected.size(), ErrorCode.values().length, "错误码数量应与契约一致");
        for (ErrorCode code : ErrorCode.values()) {
            assertEquals(expected.get(code), code.status().value(), code.name() + " 的 HTTP 状态不应变化");
            assertFalse(code.defaultMessage().isBlank(), code.name() + " 应有默认提示");
        }
    }

    @Test
    void successResponseUsesStableJsonShape() throws Exception {
        String json = JSON.writeValueAsString(ApiResponse.success(Map.of("id", 7)));

        assertEquals("{\"code\":\"SUCCESS\",\"message\":\"Success\",\"data\":{\"id\":7}}", json);
    }

    @Test
    void failureResponseUsesStableJsonShape() throws Exception {
        String json = JSON.writeValueAsString(ApiResponse.failure(ErrorCode.INVALID_ARGUMENT));

        assertEquals("{\"code\":\"INVALID_ARGUMENT\",\"message\":\"Invalid request parameters\",\"data\":null}", json);
        assertFalse(json.contains("stackTrace"));
    }

    @Test
    void failureResponseCannotUseSuccessCode() {
        assertThrows(IllegalArgumentException.class, () -> ApiResponse.failure(ErrorCode.SUCCESS));
        assertThrows(IllegalArgumentException.class, () -> new ApiException(ErrorCode.SUCCESS));
        assertThrows(NullPointerException.class, () -> ApiResponse.failure(null));
    }

    @Test
    void validationDataIsImmutableAndNormalized() {
        List<ValidationViolation> input = new ArrayList<>();
        input.add(new ValidationViolation(" ", " "));
        ValidationErrorData data = new ValidationErrorData(input);
        input.clear();

        assertEquals(1, data.violations().size());
        assertEquals("_global", data.violations().get(0).field());
        assertEquals("invalid value", data.violations().get(0).message());
        assertThrows(UnsupportedOperationException.class,
                () -> data.violations().add(new ValidationViolation("name", "must not be blank")));
    }

    @Test
    void apiExceptionCarriesOnlyCodeAndSafeData() {
        ApiException exception = new ApiException(ErrorCode.BUSINESS_CONFLICT, Map.of("reason", "duplicate"));

        assertEquals(ErrorCode.BUSINESS_CONFLICT, exception.errorCode());
        assertEquals(Map.of("reason", "duplicate"), exception.data());
        assertEquals("BUSINESS_CONFLICT", exception.getMessage());
    }
}
