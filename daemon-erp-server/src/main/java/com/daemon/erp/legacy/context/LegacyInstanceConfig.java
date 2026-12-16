package com.daemon.erp.legacy.context;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * 原生运行上下文配置。本轮只支持单一 SQLite 数据库文件。
 */
public record LegacyInstanceConfig(Path databaseFile) {

    private static final String SQLITE_HEADER = "SQLite format 3\u0000";

    public LegacyInstanceConfig {
        Objects.requireNonNull(databaseFile, "databaseFile");
        databaseFile = databaseFile.toAbsolutePath().normalize();
    }

    /**
     * 校验数据库文件存在、可读且为 SQLite 文件；不创建、不修改数据库。
     */
    public void validate() {
        if (!Files.isRegularFile(databaseFile)) {
            throw new IllegalArgumentException("原生 SQLite 数据库不存在: " + databaseFile);
        }
        if (!Files.isReadable(databaseFile)) {
            throw new IllegalArgumentException("原生 SQLite 数据库不可读: " + databaseFile);
        }
        byte[] header = new byte[16];
        try (InputStream in = Files.newInputStream(databaseFile)) {
            int read = in.read(header);
            if (read != 16 || !SQLITE_HEADER.equals(new String(header, StandardCharsets.ISO_8859_1))) {
                throw new IllegalArgumentException("不是有效的 SQLite 数据库: " + databaseFile);
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("无法读取原生 SQLite 数据库: " + databaseFile, e);
        }
    }

    public Path resolvedDatabaseFile() throws IOException {
        return databaseFile.toRealPath();
    }
}
