package com.daemon.erp.baseline;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 安全基线测试：Git 忽略规则、示例配置、私钥/令牌特征与自动更新边界。
 */
class SecurityBaselineTest {

    private static final Pattern PRIVATE_KEY = Pattern.compile(
            "-----BEGIN (RSA |EC |OPENSSH |DSA )?PRIVATE KEY-----");
    private static final Pattern AWS_ACCESS_KEY = Pattern.compile("AKIA[0-9A-Z]{16}");
    private static final Pattern GITHUB_TOKEN = Pattern.compile("gh[pousr]_[A-Za-z0-9]{20,}");
    private static final Pattern OPENAI_KEY = Pattern.compile("sk-[A-Za-z0-9]{20,}");

    @Test
    void gitignoreCoversRuntimeArtifactsAndKeepsTestSources() throws Exception {
        List<String> lines = Files.readAllLines(TestSupport.projectRoot().resolve(".gitignore"),
                StandardCharsets.UTF_8);
        assertTrue(lines.contains("/dev/"), "根目录开发实例目录 /dev/ 必须被忽略");
        assertFalse(lines.contains("dev/"), "不得使用会误伤 scripts/dev 与 src/**/dev 的 dev/ 规则");
        assertTrue(lines.contains("target"), "构建输出 target 必须被忽略");
        assertTrue(lines.stream().anyMatch(line -> line.startsWith("test/data/")),
                "旧 test 运行数据应按子目录忽略");
        assertFalse(lines.contains("tests") || lines.contains("tests/"),
                "自动化测试源码目录 tests/ 不得被忽略");
    }

    @Test
    void configTemplatesContainNoRealCredentialsOrPrivateKeys() throws Exception {
        for (Path file : List.of(
                TestSupport.projectRoot().resolve("scripts").resolve("bs.cfg"),
                TestSupport.projectRoot().resolve("scripts").resolve("bs.cfg.sqlite"),
                TestSupport.projectRoot().resolve("scripts").resolve("bs.cfg.sqlite.linux"),
                TestSupport.projectRoot().resolve("scripts").resolve("bs.cfg.us"),
                TestSupport.projectRoot().resolve("sf").resolve("conf").resolve("web.properties"),
                TestSupport.projectRoot().resolve("src").resolve("resources").resolve("bs.properties"))) {
            assertTrue(Files.isRegularFile(file), "示例配置应保留: " + file);
            String text = Files.readString(file, StandardCharsets.UTF_8);
            assertFalse(PRIVATE_KEY.matcher(text).find(), "配置中不得包含私钥: " + file);
            assertFalse(AWS_ACCESS_KEY.matcher(text).find(), "配置中不得包含 AWS Key: " + file);
            assertFalse(GITHUB_TOKEN.matcher(text).find(), "配置中不得包含 GitHub Token: " + file);
            assertFalse(OPENAI_KEY.matcher(text).find(), "配置中不得包含 API Key: " + file);
        }
    }

    @Test
    void webPropertiesRemainDocumentedSampleConfiguration() throws Exception {
        Path web = TestSupport.projectRoot().resolve("sf").resolve("conf").resolve("web.properties");
        String text = Files.readString(web, StandardCharsets.UTF_8);
        assertTrue(text.contains("keystore="), "web.properties 是 HTTPS 示例配置，应保留");
        assertTrue(text.contains("some/path/somecert.p12"), "示例路径不应包含真实私人路径");
    }

    @Test
    void buildFilesDoNotContainDeveloperAbsolutePaths() throws Exception {
        for (Path file : List.of(
                TestSupport.projectRoot().resolve("pom.xml"),
                TestSupport.projectRoot().resolve("build.xml"))) {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            assertFalse(text.contains("/Users/"), "构建文件不得包含开发者私人绝对路径: " + file);
            assertFalse(text.contains("/home/"), "构建文件不得包含开发者私人绝对路径: " + file);
        }
    }

    @Test
    void autoUpdateTargetIsNotPresentInWorkspace() {
        assertFalse(Files.exists(TestSupport.projectRoot().resolve("dist").resolve("blueseer.jar")),
                "不得放置 dist/blueseer.jar，避免上游自动更新逻辑覆盖 DaemonERP 制品");
        assertFalse(Files.exists(TestSupport.projectRoot().resolve("blueseer.jar")),
                "不得在工程根目录放置上游 blueseer.jar");
    }
}
