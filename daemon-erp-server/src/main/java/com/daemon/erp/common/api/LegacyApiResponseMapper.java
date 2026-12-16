package com.daemon.erp.common.api;

import com.daemon.erp.common.exception.ApiException;
import com.daemon.erp.legacy.model.LegacyQueryResult;
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * 把原生只读调用结果转换为公共 API 响应或业务异常。
 * 原生 NOT_FOUND/FAILURE 的内部消息不会传给客户端。
 */
@Component
public class LegacyApiResponseMapper {

    public <T> ApiResponse<T> toResponse(LegacyQueryResult<T> result) {
        Objects.requireNonNull(result, "result");
        return switch (result.status()) {
            case SUCCESS -> ApiResponse.success(result.value());
            case NOT_FOUND -> throw new ApiException(ErrorCode.RESOURCE_NOT_FOUND);
            case FAILURE -> throw new ApiException(ErrorCode.LEGACY_OPERATION_FAILED);
        };
    }
}
