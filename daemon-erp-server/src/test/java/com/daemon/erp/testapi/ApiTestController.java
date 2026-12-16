package com.daemon.erp.testapi;

import com.daemon.erp.common.api.ApiResponse;
import com.daemon.erp.common.api.ErrorCode;
import com.daemon.erp.common.api.LegacyApiResponseMapper;
import com.daemon.erp.common.exception.ApiException;
import com.daemon.erp.datasource.ErpDataSourceException;
import com.daemon.erp.legacy.context.LegacyContextNotInitializedException;
import com.daemon.erp.legacy.context.LegacyInvocationException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 仅存在于测试源码的 API 规范验证入口，不进入正式运行 JAR。
 */
@RestController
@RequestMapping("/test-api")
@Validated
public class ApiTestController {

    private final LegacyApiResponseMapper legacyMapper;

    public ApiTestController(LegacyApiResponseMapper legacyMapper) {
        this.legacyMapper = legacyMapper;
    }

    @GetMapping("/success")
    public ApiResponse<Map<String, Object>> success() {
        return ApiResponse.success(Map.of(
                "id", 7,
                "name", "demo",
                "tags", List.of("a", "b")));
    }

    @GetMapping("/empty")
    public ApiResponse<Void> empty() {
        return ApiResponse.success();
    }

    @PostMapping(value = "/validate", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<ValidationRequest> validate(@Valid @RequestBody ValidationRequest request) {
        return ApiResponse.success(request);
    }

    @GetMapping("/query")
    public ApiResponse<Integer> query(@RequestParam @Min(1) @Max(9) int count) {
        return ApiResponse.success(count);
    }

    @GetMapping("/items/{id}")
    public ApiResponse<String> item(@PathVariable @Pattern(regexp = "ITEM-\\d+") String id) {
        return ApiResponse.success(id);
    }

    @GetMapping("/required")
    public ApiResponse<String> required(@RequestParam String value) {
        return ApiResponse.success(value);
    }

    @GetMapping("/only-get")
    public ApiResponse<String> onlyGet() {
        return ApiResponse.success("GET only");
    }

    @GetMapping("/conflict")
    public ApiResponse<Void> conflict() {
        throw new ApiException(ErrorCode.BUSINESS_CONFLICT);
    }

    @GetMapping("/not-found")
    public ApiResponse<Void> notFound() {
        throw new ApiException(ErrorCode.RESOURCE_NOT_FOUND);
    }

    @GetMapping("/datasource")
    public ApiResponse<Void> datasourceUnavailable() {
        throw new ErpDataSourceException("test datasource unavailable");
    }

    @GetMapping("/legacy-context")
    public ApiResponse<Void> legacyContextUnavailable() {
        throw new LegacyContextNotInitializedException("legacy context not initialized");
    }

    @GetMapping("/legacy-failure")
    public ApiResponse<Void> legacyFailure() {
        throw new LegacyInvocationException("legacy failure",
                new IllegalStateException("SQL secret token"));
    }

    @GetMapping("/unknown")
    public ApiResponse<Void> unknown() {
        throw new IllegalStateException("boom secret stack");
    }
}
