package com.daemon.erp.common.api;

import com.daemon.erp.common.exception.ApiException;
import com.daemon.erp.legacy.model.LegacyQueryResult;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 原生调用结果到公共 API 响应的转换测试。
 */
class LegacyApiResponseMapperTest {

    private final LegacyApiResponseMapper mapper = new LegacyApiResponseMapper();

    @Test
    void successKeepsBusinessValue() {
        ApiResponse<String> response = mapper.toResponse(LegacyQueryResult.success("SITE-1"));

        assertEquals(ErrorCode.SUCCESS, response.code());
        assertEquals("SITE-1", response.data());
    }

    @Test
    void notFoundBecomesResourceNotFound() {
        ApiException exception = assertThrows(ApiException.class,
                () -> mapper.toResponse(LegacyQueryResult.notFound("SITE-404")));

        assertEquals(ErrorCode.RESOURCE_NOT_FOUND, exception.errorCode());
        assertNull(exception.data());
        assertFalse(exception.getMessage().contains("SITE-404"), "不得暴露原生未找到明细");
    }

    @Test
    void failureBecomesLegacyOperationFailedWithoutNativeMessage() {
        ApiException exception = assertThrows(ApiException.class,
                () -> mapper.toResponse(LegacyQueryResult.failure("SQL secret: select * from users")));

        assertEquals(ErrorCode.LEGACY_OPERATION_FAILED, exception.errorCode());
        assertNull(exception.data());
        assertEquals("LEGACY_OPERATION_FAILED", exception.getMessage());
        assertFalse(exception.getMessage().contains("SQL secret"), "不得暴露原生失败详情");
    }

    @Test
    void nullResultIsRejected() {
        assertThrows(NullPointerException.class, () -> mapper.toResponse(null));
    }
}
