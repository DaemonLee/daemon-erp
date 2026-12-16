package com.daemon.erp.dev;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 实例目录替换失败时回滚逻辑测试。位于 com.daemon.erp.dev 包内以调用包级安装方法。
 */
class DevInstanceInstallTest {

    @Test
    void failedInstallRestoresOriginalInstance(@TempDir Path tempDir) throws Exception {
        Path instance = tempDir.resolve("instance");
        Files.createDirectories(instance);
        Files.writeString(instance.resolve("business.txt"), "original-data", StandardCharsets.UTF_8);

        Path missingPrepared = tempDir.resolve("missing-prepared");
        assertThrows(IOException.class,
                () -> DevInstanceManager.installPreparedInstance(missingPrepared, instance));

        assertTrue(Files.isDirectory(instance), "替换失败后必须恢复原实例目录");
        assertEquals("original-data",
                Files.readString(instance.resolve("business.txt"), StandardCharsets.UTF_8),
                "替换失败后原实例业务文件不得丢失");
        try (Stream<Path> stream = Files.list(tempDir)) {
            assertFalse(stream.anyMatch(p -> p.getFileName().toString().startsWith(".daemon-erp-old-")),
                    "恢复后不应遗留回滚目录");
        }
    }

    @Test
    void successfulInstallReplacesInstanceAndRemovesRollbackDirectory(@TempDir Path tempDir) throws Exception {
        Path instance = tempDir.resolve("instance");
        Files.createDirectories(instance);
        Files.writeString(instance.resolve("old.txt"), "old", StandardCharsets.UTF_8);
        Path prepared = tempDir.resolve(".daemon-erp-init-test");
        Files.createDirectories(prepared);
        Files.writeString(prepared.resolve("new.txt"), "new", StandardCharsets.UTF_8);

        DevInstanceManager.installPreparedInstance(prepared, instance);

        assertFalse(Files.exists(instance.resolve("old.txt")), "旧实例内容应被替换");
        assertEquals("new", Files.readString(instance.resolve("new.txt"), StandardCharsets.UTF_8));
        assertFalse(Files.exists(prepared), "已安装的临时目录不应保留");
    }
}
