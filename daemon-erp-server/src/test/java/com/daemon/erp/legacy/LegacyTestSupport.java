package com.daemon.erp.legacy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 兼容层测试公共方法：只使用临时数据库副本，不操作真实开发实例或模板。
 */
final class LegacyTestSupport {

    private LegacyTestSupport() {
    }

    static Path projectRoot() {
        Path current = Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize();
        for (int i = 0; i < 5 && current != null; i++) {
            if (Files.isRegularFile(current.resolve("sf/data/en/bsdb.db"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("无法定位工程根目录（缺少 sf/data/en/bsdb.db）");
    }

    static Path copyDatabase(Path tempDir) throws IOException {
        Path source = projectRoot().resolve("sf/data/en/bsdb.db");
        Path target = tempDir.resolve("legacy-bsdb.db");
        Files.copy(source, target);
        return target;
    }
}
