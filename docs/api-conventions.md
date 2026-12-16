# DaemonERP API 规范（阶段 2.4）

本文件记录 `daemon-erp-server` 统一 API 响应、错误码、参数校验、全局异常处理和原生失败状态转换的实际约定。实现代码位于 `com.daemon.erp.common.api`、`com.daemon.erp.common.exception` 和 `com.daemon.erp.common.api.LegacyApiResponseMapper`。

## 一、适用范围

- 适用于后续新增的业务 REST 接口与所有 HTTP 异常响应。
- `GET /api/system/health`、`GET /api/system/info` 属于既有基础运行状态接口，保持原有响应结构，不使用统一响应包装。
- 不通过 `ResponseBodyAdvice` 全局包装正常响应，避免影响文件下载、流式响应、监控等特殊接口。Controller 必须显式返回统一响应对象。

## 二、统一成功响应

```json
{
  "code": "SUCCESS",
  "message": "Success",
  "data": {
    "id": 7,
    "name": "demo"
  }
}
```

无业务数据：

```json
{
  "code": "SUCCESS",
  "message": "Success",
  "data": null
}
```

对应实际代码（`ApiResponse`）：

```java
return ApiResponse.success(dto);   // 携带业务数据
return ApiResponse.success();      // 无业务数据
```

字段固定为 `code`、`message`、`data`，顺序与含义不随接口变化。`code` 使用错误码枚举名，客户端只依赖 `code` 判断结果，不解析 `message` 文本。

## 三、统一失败响应

```json
{
  "code": "RESOURCE_NOT_FOUND",
  "message": "Resource not found",
  "data": null
}
```

失败响应由全局异常处理器生成，业务代码不应手工拼装失败 JSON：

```java
throw new ApiException(ErrorCode.RESOURCE_NOT_FOUND);
```

`ApiException` 只携带稳定错误码和可选的安全数据，禁止使用 `SUCCESS`；构造参数中的 `data` 会原样放入响应 `data`，不得放入异常对象、SQL、凭据或原生内部对象。

## 四、错误码与 HTTP 状态码

错误码与 HTTP 状态码分离：`code` 是稳定业务标识，HTTP 状态码表达协议语义，不使用 HTTP 200 包装失败响应。

| 错误码 | 含义 | HTTP 状态码 |
| --- | --- | --- |
| `SUCCESS` | 请求成功 | 200 |
| `INVALID_ARGUMENT` | 请求参数错误（含参数校验失败） | 400 |
| `MALFORMED_REQUEST` | 请求体格式错误 | 400 |
| `RESOURCE_NOT_FOUND` | 请求资源或接口不存在 | 404 |
| `METHOD_NOT_ALLOWED` | HTTP 方法不支持 | 405 |
| `UNSUPPORTED_MEDIA_TYPE` | 请求媒体类型不支持 | 415 |
| `BUSINESS_CONFLICT` | 业务状态冲突 | 409 |
| `DATASOURCE_UNAVAILABLE` | 数据源未启用或不可用 | 503 |
| `LEGACY_OPERATION_FAILED` | 原生业务调用失败 | 500 |
| `INTERNAL_ERROR` | 未知系统异常 | 500 |

本轮不定义认证、权限及各业务专项错误码；原生 ERP 内部数字状态码不直接对外暴露。

## 五、参数校验

依赖：`spring-boot-starter-validation`（Hibernate Validator），支持 `@NotNull`、`@NotBlank`、`@Size`、`@Min`、`@Max`、`@Positive`、`@Pattern`、`@Valid`、`@Validated`。

请求 DTO 示例：

```java
public record CreateOrderRequest(
        @NotBlank @Size(max = 32) String orderNo,
        @NotNull @Positive Integer quantity,
        @Valid CustomerRef customer) {
}
```

Controller 示例：

```java
@PostMapping("/api/orders")
public ApiResponse<OrderDto> create(@Valid @RequestBody CreateOrderRequest request) {
    return ApiResponse.success(orderService.create(request));
}
```

查询参数与路径参数同样支持约束注解：

```java
@GetMapping("/api/orders")
public ApiResponse<List<OrderDto>> list(@RequestParam @Min(1) @Max(200) int limit) { ... }

@GetMapping("/api/orders/{orderNo}")
public ApiResponse<OrderDto> detail(@PathVariable @Pattern(regexp = "[A-Z]{2}-\\d{6}") String orderNo) { ... }
```

校验失败统一返回 HTTP 400、`code=INVALID_ARGUMENT`，`data.violations` 按字段名排序，便于前端表单逐字段展示：

```json
{
  "code": "INVALID_ARGUMENT",
  "message": "Invalid request parameters",
  "data": {
    "violations": [
      { "field": "name", "message": "must not be blank" },
      { "field": "nested.value", "message": "must not be blank" },
      { "field": "quantity", "message": "must be greater than or equal to 1" }
    ]
  }
}
```

约定：

- 支持多字段、嵌套对象（字段名使用 `nested.value`）及对象级校验错误（`_global`）。
- `violations` 只包含字段名与校验提示，不回传用户提交的参数原值。
- 缺少必要参数、参数类型转换失败同样返回 `INVALID_ARGUMENT` 400。

## 六、全局异常处理

`GlobalExceptionHandler`（`@RestControllerAdvice`）统一处理：

| 异常 | 错误码 | HTTP |
| --- | --- | --- |
| `ApiException` | 异常携带的错误码 | 由错误码决定 |
| `MethodArgumentNotValidException` | `INVALID_ARGUMENT` | 400 |
| `HandlerMethodValidationException` | `INVALID_ARGUMENT` | 400 |
| `ConstraintViolationException` | `INVALID_ARGUMENT` | 400 |
| `MissingServletRequestParameterException` | `INVALID_ARGUMENT` | 400 |
| `MethodArgumentTypeMismatchException` | `INVALID_ARGUMENT` | 400 |
| `HttpMessageNotReadableException` | `MALFORMED_REQUEST` | 400 |
| `HttpRequestMethodNotSupportedException` | `METHOD_NOT_ALLOWED` | 405（保留 `Allow` 头） |
| `HttpMediaTypeNotSupportedException` | `UNSUPPORTED_MEDIA_TYPE` | 415（返回 `Accept` 头） |
| `NoResourceFoundException` / `NoHandlerFoundException` | `RESOURCE_NOT_FOUND` | 404 |
| `ErpDataSourceException` | `DATASOURCE_UNAVAILABLE` | 503 |
| `LegacyContextNotInitializedException` | `DATASOURCE_UNAVAILABLE` | 503 |
| `LegacyInvocationException` | `LEGACY_OPERATION_FAILED` | 500 |
| 其他 `Exception` | `INTERNAL_ERROR` | 500 |

原则：

- 未知异常只返回 `Internal server error`，不返回异常消息、类名或堆栈。
- 日志只记录异常类名；完整堆栈仅在 debug 级别记录。异常只在处理入口记录一次，避免重复记录。
- 不捕获 `Error` 等 JVM 严重错误，交给容器处理。
- 不改变 Spring MVC 正常请求处理流程，也不接管静态资源等特殊响应。

## 七、原生业务失败状态转换

原生兼容层保持独立，不依赖 Web 层。Controller 通过 `LegacyApiResponseMapper` 把 `LegacyQueryResult` 转换为公共响应：

| 原生状态 | 转换结果 | HTTP |
| --- | --- | --- |
| `SUCCESS` | `ApiResponse.success(value)` | 200 |
| `NOT_FOUND` | `ApiException(RESOURCE_NOT_FOUND)` | 404 |
| `FAILURE` | `ApiException(LEGACY_OPERATION_FAILED)` | 500 |
| 上下文未初始化（数据源未启用） | `DATASOURCE_UNAVAILABLE` | 503 |

示例：

```java
@RestController
@RequestMapping("/api/sites")
public class SiteController {

    private final LegacySiteQueryPort siteQueryPort;
    private final LegacyApiResponseMapper legacyMapper;

    @GetMapping("/{siteId}")
    public ApiResponse<LegacySite> site(@PathVariable @NotBlank String siteId) {
        return legacyMapper.toResponse(siteQueryPort.findSite(siteId));
    }
}
```

原生 `LegacyQueryResult.message` 仅用于内部排查，不会进入 HTTP 响应。原生 SQL、连接信息与内部异常不外泄。

## 八、安全要求

- 响应中不得出现异常对象、堆栈、SQL 语句、数据库地址、账号密码、Token、私钥或私人文件路径。
- 校验失败、类型转换失败和未知异常均不回显请求参数原值。
- 新增错误码时必须提供稳定名称、默认提示与 HTTP 状态，不直接复用原生错误码。
- 日志中不得输出完整请求体或凭据。

## 九、既有接口兼容约定

以下接口保持阶段 2.1 的原始响应，不套用统一响应：

```json
GET /api/system/health  ->  {"status":"UP"}
```

```json
GET /api/system/info    ->  {"name":"DaemonERP","version":"...","javaVersion":"..."}
```

HTTP 异常响应（包括访问不存在的接口）统一采用本文件定义的失败结构。

## 十、验证方式

- HTTP 集成测试：`ApiConventionIntegrationTest`（随机端口，覆盖成功、校验、404/405/415、409/503/500、敏感信息不泄露及 health/info 回归）。
- 契约单元测试：`ApiCommonTest`、`LegacyApiResponseMapperTest`。
- 测试专用 Controller（`com.daemon.erp.testapi`）仅存在于 `src/test/java`，不进入正式运行 JAR。

```bash
mvn -f daemon-erp-server/pom.xml clean test
mvn -f daemon-erp-server/pom.xml clean package
```
