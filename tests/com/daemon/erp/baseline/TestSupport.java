package com.daemon.erp.baseline;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 测试公共方法。所有测试只使用临时目录或数据库副本，不修改 sf 模板和 dev 开发实例。
 */
final class TestSupport {

    private TestSupport() {
    }

    static Path projectRoot() {
        String value = System.getProperty("daemon.erp.root");
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("系统属性 daemon.erp.root 未设置，无法定位工程根目录");
        }
        return Paths.get(value).toAbsolutePath().normalize();
    }

    static Path copyTemplateDb(Path tempDir, String language) throws IOException {
        Path source = projectRoot().resolve("sf").resolve("data").resolve(language).resolve("bsdb.db");
        if (!Files.isRegularFile(source)) {
            throw new IOException("模板数据库不存在: " + source);
        }
        Path target = tempDir.resolve(language + "-bsdb.db");
        Files.copy(source, target);
        return target;
    }

    /**
     * 构造最小模板目录，避免每个测试复制完整的 sf 资源。
     * 包含指定语言的模板数据库和 initialize 需要的运行目录。
     */
    static Path minimalTemplate(Path tempDir, String... languages) throws IOException {
        Path template = tempDir.resolve("template");
        Files.createDirectories(template.resolve("data"));
        for (String language : languages) {
            Path source = projectRoot().resolve("sf").resolve("data").resolve(language).resolve("bsdb.db");
            if (!Files.isRegularFile(source)) {
                throw new IOException("模板数据库不存在: " + source);
            }
            Path target = template.resolve("data").resolve(language).resolve("bsdb.db");
            Files.createDirectories(target.getParent());
            Files.copy(source, target);
        }
        for (String dir : new String[]{"images", "jasper", "zebra", "edi", "conf",
                "attachments", "logs", "temp", "custom", "patches"}) {
            Files.createDirectories(template.resolve(dir));
        }
        Path logging = projectRoot().resolve("sf").resolve("bslogging.properties");
        if (Files.isRegularFile(logging)) {
            Files.copy(logging, template.resolve("bslogging.properties"));
        }
        Path scripts = tempDir.resolve("scripts");
        Files.createDirectories(scripts);
        Path patch = projectRoot().resolve("scripts").resolve(".patch");
        if (Files.isRegularFile(patch)) {
            Files.copy(patch, scripts.resolve(".patch"));
        }
        return template;
    }

    static Connection sqlite(Path dbFile) throws SQLException {
        return DriverManager.getConnection("jdbc:sqlite:"
                + dbFile.toAbsolutePath().toString().replace('\\', '/'));
    }

    static Map<String, String> readProperties(Path file) throws IOException {
        Map<String, String> values = new LinkedHashMap<>();
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            int idx = trimmed.indexOf('=');
            if (idx > 0) {
                values.put(trimmed.substring(0, idx).trim(), trimmed.substring(idx + 1).trim());
            }
        }
        return values;
    }

    static String sha256(Path file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(Files.readAllBytes(file));
        StringBuilder sb = new StringBuilder();
        for (byte b : hash) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
