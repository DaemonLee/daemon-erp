package com.daemon.erp.baseline;

import net.sf.jasperreports.engine.util.JRLoader;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * JasperReports 源模板与已编译报表一致性检查。
 */
class JasperReportConsistencyTest {

    @Test
    void compiledReportsLoadAndContainNoPrivatePaths() throws Exception {
        Path dir = TestSupport.projectRoot().resolve("sf").resolve("jasper");
        List<Path> compiled = new ArrayList<>();
        try (var stream = Files.newDirectoryStream(dir, "*.jasper")) {
            for (Path path : stream) {
                compiled.add(path);
            }
        }
        assertTrue(compiled.size() >= 90, "sf/jasper 应包含完整的已编译报表");

        for (Path path : compiled) {
            Object report = JRLoader.loadObject(path.toFile());
            assertNotNull(report, "已编译报表应可被 JasperReports 加载: " + path.getFileName());
            String content = new String(Files.readAllBytes(path), StandardCharsets.ISO_8859_1);
            assertFalse(content.contains("/home/"),
                    "已编译报表不得包含原作者机器绝对路径: " + path.getFileName());
        }
    }

    @Test
    void sourceOnlyTemplatesAreKnownAndNotCompiled() {
        Path dir = TestSupport.projectRoot().resolve("sf").resolve("jasper");
        // 这两个模板属于上游历史资源：一个无法通过 Jasper 校验，一个未被引用。
        // 保留源文件用于兼容性参考，不为它们伪造编译产物。
        assertFalse(Files.exists(dir.resolve("ord_generic_zh.jasper")),
                "ord_generic_zh 仅有源模板，无已编译版本");
        assertFalse(Files.exists(dir.resolve("tubticket2.jasper")),
                "tubticket2 源模板存在字段校验问题，无已编译版本");
        assertTrue(Files.isRegularFile(dir.resolve("ord_generic_zh.jrxml")));
        assertTrue(Files.isRegularFile(dir.resolve("tubticket2.jrxml")));
    }
}
