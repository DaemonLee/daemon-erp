package com.daemon.erp.datasource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;

final class ErpDataSourceTestSupport {

    private ErpDataSourceTestSupport() {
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

    static Path copyDatabase(Path directory) throws IOException {
        Path source = projectRoot().resolve("sf/data/en/bsdb.db");
        Path target = directory.resolve("erp-bsdb.db");
        Files.copy(source, target);
        return target;
    }

    static ErpDataSourceProperties sqliteProperties(Path database) {
        ErpDataSourceProperties properties = new ErpDataSourceProperties();
        properties.setEnabled(true);
        properties.setType(ErpDataSourceType.SQLITE);
        properties.getSqlite().setPath(database.toString());
        properties.getPool().setMaxSize(2);
        properties.getPool().setMinIdle(0);
        return properties;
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
