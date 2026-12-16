package com.daemon.erp.common.exception;

import com.daemon.erp.common.api.ApiResponse;
import com.daemon.erp.common.api.ErrorCode;
import com.daemon.erp.common.api.ValidationErrorData;
import com.daemon.erp.common.api.ValidationViolation;
import com.daemon.erp.datasource.ErpDataSourceException;
import com.daemon.erp.legacy.context.LegacyContextNotInitializedException;
import com.daemon.erp.legacy.context.LegacyInvocationException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * 统一错误响应入口。只处理异常，不包装正常响应，避免影响文件、流式响应等特殊接口。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiResponse<Object>> handleApiException(ApiException ex) {
        return failure(ex.errorCode(), ex.data());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<ValidationErrorData>> handleBodyValidation(
            MethodArgumentNotValidException ex) {
        List<ValidationViolation> violations = new ArrayList<>();
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            addViolation(violations, error.getField(), error.getDefaultMessage());
        }
        for (ObjectError error : ex.getBindingResult().getGlobalErrors()) {
            addViolation(violations, error.getObjectName(), error.getDefaultMessage());
        }
        return validationFailure(violations);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ApiResponse<ValidationErrorData>> handleMethodValidation(
            HandlerMethodValidationException ex) {
        List<ValidationViolation> violations = new ArrayList<>();
        for (ParameterValidationResult result : ex.getParameterValidationResults()) {
            String field = result.getMethodParameter().getParameterName();
            for (MessageSourceResolvable error : result.getResolvableErrors()) {
                addViolation(violations, field, error.getDefaultMessage());
            }
        }
        for (MessageSourceResolvable error : ex.getCrossParameterValidationResults()) {
            addViolation(violations, "_global", error.getDefaultMessage());
        }
        return validationFailure(violations);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<ValidationErrorData>> handleConstraintViolation(
            ConstraintViolationException ex) {
        List<ValidationViolation> violations = new ArrayList<>();
        if (ex.getConstraintViolations() != null) {
            for (ConstraintViolation<?> violation : ex.getConstraintViolations()) {
                addViolation(violations, lastPathSegment(violation.getPropertyPath().toString()),
                        violation.getMessage());
            }
        }
        return validationFailure(violations);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiResponse<ValidationErrorData>> handleMissingParameter(
            MissingServletRequestParameterException ex) {
        return validationFailure(List.of(new ValidationViolation(ex.getParameterName(), "required")));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<ValidationErrorData>> handleTypeMismatch(
            MethodArgumentTypeMismatchException ex) {
        return validationFailure(List.of(new ValidationViolation(ex.getName(), "invalid type")));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Object>> handleUnreadableMessage(HttpMessageNotReadableException ex) {
        return failure(ErrorCode.MALFORMED_REQUEST, null);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Object>> handleMethodNotSupported(
            HttpRequestMethodNotSupportedException ex) {
        HttpHeaders headers = new HttpHeaders();
        Set<HttpMethod> supported = ex.getSupportedHttpMethods();
        if (supported != null && !supported.isEmpty()) {
            headers.setAllow(supported);
        }
        return failure(ErrorCode.METHOD_NOT_ALLOWED, null, headers);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiResponse<Object>> handleMediaTypeNotSupported(
            HttpMediaTypeNotSupportedException ex) {
        HttpHeaders headers = new HttpHeaders();
        List<MediaType> supported = ex.getSupportedMediaTypes();
        if (supported != null && !supported.isEmpty()) {
            headers.setAccept(supported);
        }
        return failure(ErrorCode.UNSUPPORTED_MEDIA_TYPE, null, headers);
    }

    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    public ResponseEntity<ApiResponse<Object>> handleNotFound(Exception ex) {
        return failure(ErrorCode.RESOURCE_NOT_FOUND, null);
    }

    @ExceptionHandler(ErpDataSourceException.class)
    public ResponseEntity<ApiResponse<Object>> handleDatasourceUnavailable(ErpDataSourceException ex) {
        log.warn("ERP 数据源不可用: {}", ex.getClass().getName());
        return failure(ErrorCode.DATASOURCE_UNAVAILABLE, null);
    }

    @ExceptionHandler(LegacyContextNotInitializedException.class)
    public ResponseEntity<ApiResponse<Object>> handleLegacyContextUnavailable(
            LegacyContextNotInitializedException ex) {
        log.warn("原生运行上下文未初始化");
        return failure(ErrorCode.DATASOURCE_UNAVAILABLE, null);
    }

    @ExceptionHandler(LegacyInvocationException.class)
    public ResponseEntity<ApiResponse<Object>> handleLegacyInvocation(LegacyInvocationException ex) {
        log.error("原生兼容层调用失败: {}", ex.getClass().getName());
        log.debug("原生兼容层调用失败详情", ex);
        return failure(ErrorCode.LEGACY_OPERATION_FAILED, null);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Object>> handleUnexpected(Exception ex) {
        log.error("未处理异常: {}", ex.getClass().getName());
        log.debug("未处理异常详情", ex);
        return failure(ErrorCode.INTERNAL_ERROR, null);
    }

    private static ResponseEntity<ApiResponse<ValidationErrorData>> validationFailure(
            List<ValidationViolation> violations) {
        List<ValidationViolation> sorted = new ArrayList<>(violations);
        sorted.sort(Comparator.comparing(ValidationViolation::field)
                .thenComparing(ValidationViolation::message));
        return failure(ErrorCode.INVALID_ARGUMENT, new ValidationErrorData(sorted));
    }

    private static void addViolation(List<ValidationViolation> violations, String field, String message) {
        violations.add(new ValidationViolation(field, message));
    }

    private static String lastPathSegment(String path) {
        if (path == null || path.isBlank()) {
            return "_global";
        }
        int index = path.lastIndexOf('.');
        return index >= 0 ? path.substring(index + 1) : path;
    }

    private static <T> ResponseEntity<ApiResponse<T>> failure(ErrorCode code, T data) {
        return failure(code, data, new HttpHeaders());
    }

    private static <T> ResponseEntity<ApiResponse<T>> failure(ErrorCode code, T data, HttpHeaders headers) {
        HttpStatus status = code.status();
        return new ResponseEntity<>(ApiResponse.failure(code, data), headers, status);
    }
}
