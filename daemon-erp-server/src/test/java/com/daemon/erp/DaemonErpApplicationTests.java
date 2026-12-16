package com.daemon.erp;

import com.daemon.erp.legacy.context.LegacyRuntimeContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;

import javax.sql.DataSource;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DaemonErpApplicationTests {

    @Autowired
    private ApplicationContext applicationContext;

    @LocalServerPort
    private int port;

    @Test
    void contextLoadsWithoutExternalServices() {
        assertNotNull(applicationContext);
        assertTrue(port > 0, "随机端口应已分配");
        assertEquals(0, applicationContext.getBeanNamesForType(DataSource.class).length,
                "本阶段不应自动配置数据库或引入外部数据源");
    }

    @Test
    void healthReturnsUp() throws Exception {
        HttpResponse<String> response = get("/api/system/health");

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"status\":\"UP\""),
                "health 应返回 status=UP，实际响应: " + response.body());
    }

    @Test
    void infoReturnsApplicationMetadata() throws Exception {
        HttpResponse<String> response = get("/api/system/info");
        String body = response.body();

        assertEquals(200, response.statusCode());
        assertTrue(body.contains("\"name\":\"DaemonERP\""), "info 应包含项目名称: " + body);
        assertTrue(body.contains("\"version\":\"1.0.0-SNAPSHOT\""), "info 应包含构建版本: " + body);
        assertTrue(body.contains("\"javaVersion\":\"" + System.getProperty("java.version") + "\""),
                "info 应包含 Java 运行版本: " + body);
    }

    @Test
    void unknownEndpointReturns404() throws Exception {
        HttpResponse<String> response = get("/api/system/not-found");

        assertEquals(404, response.statusCode());
    }

    @Test
    void legacyLayerDoesNotLeakNativeInfrastructureIntoSpringBoot() {
        assertEquals(0, applicationContext.getBeanNamesForType(LegacyRuntimeContext.class).length,
                "未配置原生实例时，兼容层上下文不应自动成为 Spring Bean");
        assertThrows(ClassNotFoundException.class,
                () -> Class.forName("org.eclipse.jetty.server.Server"),
                "不得引入原生 Jetty 服务");
        assertThrows(ClassNotFoundException.class,
                () -> Class.forName("javax.servlet.Servlet"),
                "不得把 javax.servlet 体系带入 Spring Boot");
    }

    private HttpResponse<String> get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .GET()
                .build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    }
}
