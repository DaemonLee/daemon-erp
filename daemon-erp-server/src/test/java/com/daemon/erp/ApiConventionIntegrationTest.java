package com.daemon.erp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 通过真实 HTTP 请求验证统一响应、参数校验、全局异常处理及既有接口兼容性。
 * 测试入口位于 src/test，不会进入正式运行 JAR。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApiConventionIntegrationTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient CLIENT = HttpClient.newHttpClient();

    private static final String VALID_BODY = """
            {"name":"demo","quantity":5,"code":"AB-123","nested":{"value":"ok"},"password":"longenoughpass"}
            """.trim();

    private static final String INVALID_BODY = """
            {"name":"","quantity":0,"code":"bad","nested":{"value":""},"password":"s3cr3t"}
            """.trim();

    @LocalServerPort
    private int port;

    @Test
    void successResponseCarriesBusinessData() throws Exception {
        HttpResponse<String> response = get("/test-api/success");

        assertEquals(200, response.statusCode());
        JsonNode body = JSON.readTree(response.body());
        assertEquals("SUCCESS", body.get("code").asText());
        assertEquals("Success", body.get("message").asText());
        assertEquals(7, body.get("data").get("id").asInt());
        assertEquals("demo", body.get("data").get("name").asText());
        assertFalse(response.body().contains("stackTrace"), "响应不得包含堆栈");
        assertFalse(response.body().contains("Exception"), "响应不得包含异常类型");
    }

    @Test
    void emptySuccessResponseHasNoData() throws Exception {
        HttpResponse<String> response = get("/test-api/empty");

        assertEquals(200, response.statusCode());
        JsonNode body = JSON.readTree(response.body());
        assertEquals("SUCCESS", body.get("code").asText());
        assertTrue(body.get("data") == null || body.get("data").isNull(), "无业务数据时 data 应为 null");
    }

    @Test
    void failureResponseUsesStableCodeAndMessage() throws Exception {
        HttpResponse<String> response = get("/test-api/not-found");

        assertEquals(404, response.statusCode());
        JsonNode body = JSON.readTree(response.body());
        assertEquals("RESOURCE_NOT_FOUND", body.get("code").asText());
        assertEquals("Resource not found", body.get("message").asText());
        assertTrue(body.get("data").isNull());
    }

    @Test
    void validBodyPassesValidation() throws Exception {
        HttpResponse<String> response = postJson("/test-api/validate", VALID_BODY);

        assertEquals(200, response.statusCode());
        JsonNode body = JSON.readTree(response.body());
        assertEquals("SUCCESS", body.get("code").asText());
        assertEquals("demo", body.get("data").get("name").asText());
        assertEquals(5, body.get("data").get("quantity").asInt());
    }

    @Test
    void invalidBodyReturnsAllViolationsWithoutEchoingValues() throws Exception {
        HttpResponse<String> response = postJson("/test-api/validate", INVALID_BODY);

        assertEquals(400, response.statusCode());
        JsonNode body = JSON.readTree(response.body());
        assertEquals("INVALID_ARGUMENT", body.get("code").asText());
        assertEquals("Invalid request parameters", body.get("message").asText());

        Set<String> fields = violationFields(body);
        assertTrue(fields.containsAll(List.of("name", "quantity", "code", "nested.value", "password")),
                "应完整返回多字段及嵌套对象校验错误，实际: " + fields);
        assertFalse(response.body().contains("s3cr3t"), "响应不得回显敏感参数原值");
    }

    @Test
    void queryParameterOutOfRangeIsRejected() throws Exception {
        HttpResponse<String> response = get("/test-api/query?count=0");

        assertEquals(400, response.statusCode());
        JsonNode body = JSON.readTree(response.body());
        assertEquals("INVALID_ARGUMENT", body.get("code").asText());
        assertTrue(violationFields(body).contains("count"));
    }

    @Test
    void queryParameterTypeMismatchIsRejected() throws Exception {
        HttpResponse<String> response = get("/test-api/query?count=abc");

        assertEquals(400, response.statusCode());
        JsonNode body = JSON.readTree(response.body());
        assertEquals("INVALID_ARGUMENT", body.get("code").asText());
        assertTrue(violationFields(body).contains("count"));
    }

    @Test
    void pathParameterPatternIsValidated() throws Exception {
        HttpResponse<String> response = get("/test-api/items/BAD");

        assertEquals(400, response.statusCode());
        JsonNode body = JSON.readTree(response.body());
        assertEquals("INVALID_ARGUMENT", body.get("code").asText());
        assertTrue(violationFields(body).contains("id"));
    }

    @Test
    void missingRequiredParameterIsRejected() throws Exception {
        HttpResponse<String> response = get("/test-api/required");

        assertEquals(400, response.statusCode());
        JsonNode body = JSON.readTree(response.body());
        assertEquals("INVALID_ARGUMENT", body.get("code").asText());
        assertTrue(violationFields(body).contains("value"));
    }

    @Test
    void malformedJsonReturnsMalformedRequest() throws Exception {
        HttpResponse<String> response = postJson("/test-api/validate", "{");

        assertEquals(400, response.statusCode());
        JsonNode body = JSON.readTree(response.body());
        assertEquals("MALFORMED_REQUEST", body.get("code").asText());
        assertTrue(body.get("data").isNull());
    }

    @Test
    void unsupportedMethodReturns405WithAllowHeader() throws Exception {
        HttpResponse<String> response = postNoBody("/test-api/only-get");

        assertEquals(405, response.statusCode());
        String allow = response.headers().firstValue("Allow").orElse("");
        assertTrue(allow.contains("GET"), "405 响应应保留 Allow 头，实际: " + allow);
        assertEquals("METHOD_NOT_ALLOWED", JSON.readTree(response.body()).get("code").asText());
    }

    @Test
    void unsupportedMediaTypeReturns415() throws Exception {
        HttpResponse<String> response = post("/test-api/validate", "plain", "text/plain");

        assertEquals(415, response.statusCode());
        assertEquals("UNSUPPORTED_MEDIA_TYPE", JSON.readTree(response.body()).get("code").asText());
    }

    @Test
    void unknownEndpointReturnsUnified404() throws Exception {
        HttpResponse<String> response = get("/test-api/does-not-exist");

        assertEquals(404, response.statusCode());
        assertEquals("RESOURCE_NOT_FOUND", JSON.readTree(response.body()).get("code").asText());
    }

    @Test
    void businessConflictReturns409() throws Exception {
        HttpResponse<String> response = get("/test-api/conflict");

        assertEquals(409, response.statusCode());
        assertEquals("BUSINESS_CONFLICT", JSON.readTree(response.body()).get("code").asText());
    }

    @Test
    void datasourceUnavailableReturns503() throws Exception {
        HttpResponse<String> response = get("/test-api/datasource");

        assertEquals(503, response.statusCode());
        assertEquals("DATASOURCE_UNAVAILABLE", JSON.readTree(response.body()).get("code").asText());
    }

    @Test
    void uninitializedLegacyContextReturns503() throws Exception {
        HttpResponse<String> response = get("/test-api/legacy-context");

        assertEquals(503, response.statusCode());
        assertEquals("DATASOURCE_UNAVAILABLE", JSON.readTree(response.body()).get("code").asText());
    }

    @Test
    void legacyFailureReturns500WithoutInternalDetails() throws Exception {
        HttpResponse<String> response = get("/test-api/legacy-failure");

        assertEquals(500, response.statusCode());
        JsonNode body = JSON.readTree(response.body());
        assertEquals("LEGACY_OPERATION_FAILED", body.get("code").asText());
        assertFalse(response.body().contains("SQL secret"), "不得暴露原生内部错误信息");
        assertFalse(response.body().contains("IllegalStateException"), "不得暴露内部异常类型");
    }

    @Test
    void unexpectedExceptionReturnsSafe500() throws Exception {
        HttpResponse<String> response = get("/test-api/unknown");

        assertEquals(500, response.statusCode());
        JsonNode body = JSON.readTree(response.body());
        assertEquals("INTERNAL_ERROR", body.get("code").asText());
        assertEquals("Internal server error", body.get("message").asText());
        assertFalse(response.body().contains("boom secret"), "不得暴露内部异常消息");
        assertFalse(response.body().contains("IllegalStateException"), "不得暴露内部异常类型");
        assertFalse(response.body().contains("com.daemon.erp"), "不得暴露内部包路径或堆栈");
    }

    @Test
    void healthContractIsUnchanged() throws Exception {
        HttpResponse<String> response = get("/api/system/health");

        assertEquals(200, response.statusCode());
        assertEquals("{\"status\":\"UP\"}", response.body());
    }

    @Test
    void infoContractIsUnchanged() throws Exception {
        HttpResponse<String> response = get("/api/system/info");

        assertEquals(200, response.statusCode());
        JsonNode body = JSON.readTree(response.body());
        assertFalse(body.has("code"), "info 不应被统一响应包装");
        assertEquals("DaemonERP", body.get("name").asText());
        assertEquals("1.0.0-SNAPSHOT", body.get("version").asText());
        assertEquals(System.getProperty("java.version"), body.get("javaVersion").asText());
    }

    private static Set<String> violationFields(JsonNode body) {
        JsonNode violations = body.path("data").path("violations");
        assertTrue(violations.isArray(), "校验失败响应应包含 violations 数组: " + body);
        Set<String> fields = new HashSet<>();
        for (JsonNode violation : violations) {
            String field = violation.path("field").asText();
            assertFalse(field.isBlank(), "violation.field 不应为空");
            assertFalse(violation.path("message").asText().isBlank(), "violation.message 不应为空");
            fields.add(field);
        }
        return fields;
    }

    private HttpResponse<String> get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(uri(path)).GET().build();
        return CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> postJson(String path, String body) throws Exception {
        return post(path, body, "application/json");
    }

    private HttpResponse<String> post(String path, String body, String contentType) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(uri(path))
                .header("Content-Type", contentType)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        return CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> postNoBody(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(uri(path))
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();
        return CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        assertNotNull(path);
        return URI.create("http://127.0.0.1:" + port + path);
    }
}
