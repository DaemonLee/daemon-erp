package com.daemon.erp.baseline;

import com.daemon.erp.dev.DevInstanceManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 通过真实 CLI 入口（DevInstanceManager.main）验证语言参数处理。
 */
class DevInstanceCliTest {

    @TempDir
    Path tempDir;

    private Path template;

    @BeforeEach
    void setUp() throws Exception {
        template = TestSupport.minimalTemplate(tempDir, "en", "zh");
    }

    @Test
    void initDefaultsToEnglishAndResetPreservesChinese() throws Exception {
        Path defaultInstance = tempDir.resolve("default-instance");
        CliResult defaultInit = runCli("init",
                "--template", template.toString(),
                "--instance", defaultInstance.toString(),
                "--root", tempDir.toString());
        assertEquals(0, defaultInit.exitCode(), defaultInit.output());
        assertEquals("en", config(defaultInstance).get("LANGUAGE"), "首次初始化未指定语言时应为英文");

        Path zhInstance = tempDir.resolve("zh-instance");
        CliResult zhInit = runCli("init", "--lang", "zh",
                "--template", template.toString(),
                "--instance", zhInstance.toString(),
                "--root", tempDir.toString());
        assertEquals(0, zhInit.exitCode(), zhInit.output());
        assertEquals("zh", config(zhInstance).get("LANGUAGE"));

        CliResult resetWithoutLang = runCli("reset", "--yes",
                "--template", template.toString(),
                "--instance", zhInstance.toString(),
                "--root", tempDir.toString());
        assertEquals(0, resetWithoutLang.exitCode(), resetWithoutLang.output());
        Map<String, String> afterReset = config(zhInstance);
        assertEquals("zh", afterReset.get("LANGUAGE"), "reset 未指定语言时必须保留中文");
        assertEquals("data/zh/bsdb.db", afterReset.get("DB"));
        assertTrue(Files.isRegularFile(zhInstance.resolve("data/zh/bsdb.db")));

        CliResult resetToEnglish = runCli("reset", "--yes", "--lang", "en",
                "--template", template.toString(),
                "--instance", zhInstance.toString(),
                "--root", tempDir.toString());
        assertEquals(0, resetToEnglish.exitCode(), resetToEnglish.output());
        Map<String, String> afterSwitch = config(zhInstance);
        assertEquals("en", afterSwitch.get("LANGUAGE"), "显式指定 --lang en 时应切换语言");
        assertEquals("data/en/bsdb.db", afterSwitch.get("DB"));
    }

    @Test
    void invalidLanguageIsRejectedByCli() throws Exception {
        Path instance = tempDir.resolve("invalid-instance");
        CliResult result = runCli("init", "--lang", "xx",
                "--template", template.toString(),
                "--instance", instance.toString(),
                "--root", tempDir.toString());

        assertEquals(2, result.exitCode(), result.output());
        assertTrue(result.output().contains("不支持的语言"), result.output());
        assertFalse(Files.exists(instance), "非法语言参数不得创建实例");
    }

    @Test
    void verifyReturnsNonZeroForInvalidDatabaseType() throws Exception {
        Path instance = tempDir.resolve("typo-instance");
        CliResult init = runCli("init",
                "--template", template.toString(),
                "--instance", instance.toString(),
                "--root", tempDir.toString());
        assertEquals(0, init.exitCode(), init.output());
        Files.writeString(instance.resolve("bs.cfg"), String.join("\n",
                "DBTYPE=typo",
                "DB=data/en/bsdb.db",
                "USER=bs_user",
                "PASS=bspasswd",
                "IP=localhost",
                "PORT=3306",
                "DRIVER=org.sqlite.JDBC",
                "LANGUAGE=en",
                "COUNTRY=US",
                "") + "\n", StandardCharsets.UTF_8);

        CliResult verify = runCli("verify", "--instance", instance.toString(),
                "--root", tempDir.toString());

        assertEquals(1, verify.exitCode(), verify.output());
        assertTrue(verify.output().contains("不支持的数据库类型"), verify.output());
    }

    private static Map<String, String> config(Path instance) throws Exception {
        return TestSupport.readProperties(instance.resolve("bs.cfg"));
    }

    private static CliResult runCli(String... args) throws Exception {
        List<String> command = new ArrayList<>();
        command.add(Paths.get(System.getProperty("java.home"), "bin", "java").toString());
        command.add("-cp");
        command.add(absoluteClasspath());
        command.add(DevInstanceManager.class.getName());
        command.addAll(Arrays.asList(args));

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(process.waitFor(60, TimeUnit.SECONDS), "CLI 进程超时");
        return new CliResult(process.exitValue(), output);
    }

    private static String absoluteClasspath() {
        return Arrays.stream(System.getProperty("java.class.path").split(File.pathSeparator))
                .map(entry -> Paths.get(entry).toAbsolutePath().normalize().toString())
                .collect(Collectors.joining(File.pathSeparator));
    }

    private record CliResult(int exitCode, String output) {
    }
}
