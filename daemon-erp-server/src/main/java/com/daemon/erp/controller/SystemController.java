package com.daemon.erp.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/system")
public class SystemController {

    private final String applicationName;
    private final String applicationVersion;

    public SystemController(@Value("${daemon-erp.name}") String applicationName,
                            @Value("${daemon-erp.version}") String applicationVersion) {
        this.applicationName = applicationName;
        this.applicationVersion = applicationVersion;
    }

    /**
     * 仅表示当前 Spring Boot HTTP 服务可以正常响应请求。
     * 不代表数据库、原生 ERP 业务或外部依赖可用。
     */
    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "UP");
    }

    /**
     * 返回基础应用信息，不包含环境变量、主机路径或任何凭据。
     */
    @GetMapping("/info")
    public Map<String, String> info() {
        return Map.of(
                "name", applicationName,
                "version", applicationVersion,
                "javaVersion", System.getProperty("java.version", "unknown")
        );
    }
}
