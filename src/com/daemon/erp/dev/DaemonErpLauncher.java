/*
 * DaemonERP 启动入口。
 *
 * 原生桌面程序入口仍为 bsmf.MainFrame。本类只做三件事：
 * 1. 在进入 Swing 之前输出可诊断的启动信息（Java 版本、工作目录、实例目录、配置与数据库位置）；
 * 2. 校验运行目录中是否存在 bs.cfg，避免 bsmf.MainFrame 因缺少配置静默退出；
 * 3. 将启动委托给 bsmf.MainFrame.main，保持原有登录、菜单、权限和业务逻辑不变。
 *
 * 注意：bsmf.MainFrame 读取的是当前 JVM 工作目录下的相对路径（bs.cfg、data、images、
 * jasper、edi、conf、logs、temp）。因此启动脚本必须先 cd 到开发实例目录，再调用本类。
 */
package com.daemon.erp.dev;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class DaemonErpLauncher {

    private static final String APP_NAME = "DaemonERP";
    private static final String DEFAULT_VERSION = "1.0.0-SNAPSHOT";
    private static final int EXIT_CONFIG_MISSING = 2;
    private static final int EXIT_INSTANCE_BUSY = 4;

    private DaemonErpLauncher() {
    }

    public static void main(String[] args) {
        Path workingDir = Paths.get("").toAbsolutePath().normalize();
        Path instanceDir = resolveInstanceDir(workingDir);
        boolean diagnoseOnly = hasArg(args, "--diagnose");

        List<String> report = collectDiagnostics(workingDir, instanceDir, args);
        report.forEach(System.out::println);

        Path configFile = resolveConfigFile(workingDir, args);
        if (Files.isRegularFile(configFile)) {
            appendStartupLog(workingDir, report);
        }

        if (diagnoseOnly) {
            return;
        }

        if (!Files.isRegularFile(configFile)) {
            System.err.println();
            System.err.println("[DaemonERP] 启动终止：当前工作目录缺少 " + configFile.getFileName() + "。");
            System.err.println("  当前工作目录: " + workingDir);
            System.err.println("  正确的启动方式:");
            System.err.println("    scripts/dev/init.sh   # 首次创建开发实例（不会覆盖已有实例）");
            System.err.println("    scripts/dev/start.sh  # 从开发实例目录启动");
            System.exit(EXIT_CONFIG_MISSING);
            return;
        }

        configureMacOsApplicationName();
        String[] forwarded = filterOut(args, "--diagnose");
        try (DevInstanceManager.InstanceLock lock = DevInstanceManager.tryAcquireLock(workingDir)) {
            if (!lock.held()) {
                System.err.println("[DaemonERP] 实例正在运行或被其他操作锁定: " + workingDir);
                System.err.println("  如确需重置，请先关闭正在运行的 DaemonERP。");
                System.exit(EXIT_INSTANCE_BUSY);
                return;
            }
            bsmf.MainFrame.main(forwarded);
        } catch (IOException e) {
            System.err.println("[DaemonERP] 无法获取实例运行锁: " + e.getMessage());
            System.exit(EXIT_INSTANCE_BUSY);
        }
    }

    /**
     * 解析开发实例目录。优先级：-Ddaemon.erp.instance > 环境变量 DAEMON_ERP_INSTANCE > 当前工作目录。
     * 仅用于诊断展示；实际运行目录仍由 JVM 工作目录决定。
     */
    public static Path resolveInstanceDir(Path workingDir) {
        String prop = System.getProperty("daemon.erp.instance");
        if (prop != null && !prop.isBlank()) {
            return Paths.get(prop).toAbsolutePath().normalize();
        }
        String env = System.getenv("DAEMON_ERP_INSTANCE");
        if (env != null && !env.isBlank()) {
            return Paths.get(env).toAbsolutePath().normalize();
        }
        return workingDir;
    }

    /**
     * 只读诊断信息。不创建、不删除、不修改数据库，也不创建运行目录。
     */
    public static List<String> collectDiagnostics(Path workingDir, Path instanceDir, String[] args) {
        List<String> out = new ArrayList<>();
        Path configFile = resolveConfigFile(workingDir, args);

        out.add("[" + APP_NAME + "] 启动诊断");
        out.add("  项目版本: " + applicationVersion() + "（DaemonERP 工程版本）");
        out.add("  上游兼容: 数据库 ov_ctrl.ov_version 为 BlueSeer 兼容版本，启动后可在“关于”中查看");
        out.add("  Java 版本: " + System.getProperty("java.version")
                + " / " + System.getProperty("java.vendor"));
        out.add("  Java 目录: " + System.getProperty("java.home"));
        out.add("  操作系统: " + System.getProperty("os.name") + " " + System.getProperty("os.arch"));
        out.add("  工作目录: " + workingDir);
        out.add("  实例目录: " + instanceDir);
        out.add("  配置文件: " + configFile + (Files.isRegularFile(configFile) ? " [存在]" : " [缺失]"));

        if (Files.isRegularFile(configFile)) {
            Map<String, String> cfg = readConfig(configFile);
            out.add("  数据库类型: " + valueOrUnknown(cfg.get("DBTYPE")));
            out.add("  数据库驱动: " + valueOrUnknown(cfg.get("DRIVER")));
            out.add("  数据库用户: " + valueOrUnknown(cfg.get("USER")) + "（不输出口令）");
            out.add("  语言/国家: " + valueOrUnknown(cfg.get("LANGUAGE")) + "/" + valueOrUnknown(cfg.get("COUNTRY")));

            String dbType = cfg.getOrDefault("DBTYPE", "");
            String db = cfg.get("DB");
            if ("sqlite".equalsIgnoreCase(dbType) && db != null && !db.isBlank()) {
                Path dbFile = workingDir.resolve(db).normalize();
                String state;
                if (Files.isRegularFile(dbFile)) {
                    try {
                        state = "[存在, " + formatSize(Files.size(dbFile)) + "]";
                    } catch (IOException e) {
                        state = "[存在, 大小未知]";
                    }
                } else {
                    state = "[缺失，请先运行 scripts/dev/init.sh]";
                }
                out.add("  数据库文件: " + dbFile + " " + state);
            } else if ("mysql".equalsIgnoreCase(dbType)) {
                out.add("  MySQL 目标: " + valueOrUnknown(cfg.get("IP")) + ":" + valueOrUnknown(cfg.get("PORT"))
                        + "/" + valueOrUnknown(cfg.get("DB")) + "（本阶段不做连接验证）");
            } else if (db != null) {
                out.add("  数据库: " + db);
            }
        }

        out.add("  桌面框架: " + (hasClassResource("bsmf/MainFrame.class")
                ? "bsmf.MainFrame 可用" : "未找到 bsmf.MainFrame，请检查 lib/bsmf.jar 与 classpath"));
        out.add("  运行目录: " + runtimeDirectories(workingDir));

        if (!Files.isRegularFile(configFile)) {
            out.add("  提示: 缺少 bs.cfg 时 bsmf.MainFrame 会直接退出；请使用 scripts/dev/start.sh 启动。");
        }
        return out;
    }

    public static Path resolveConfigFile(Path workingDir, String[] args) {
        if (args != null) {
            for (int i = 0; i < args.length - 1; i++) {
                if ("-config".equals(args[i])) {
                    Path candidate = Paths.get(args[i + 1]);
                    return candidate.isAbsolute() ? candidate.normalize() : workingDir.resolve(candidate).normalize();
                }
            }
        }
        return workingDir.resolve("bs.cfg").normalize();
    }

    public static Map<String, String> readConfig(Path configFile) {
        Map<String, String> values = new LinkedHashMap<>();
        try {
            for (String line : Files.readAllLines(configFile, StandardCharsets.UTF_8)) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
                int idx = trimmed.indexOf('=');
                if (idx > 0) {
                    values.put(trimmed.substring(0, idx).trim(), trimmed.substring(idx + 1).trim());
                }
            }
        } catch (IOException e) {
            values.put("__read_error__", e.getMessage() == null ? e.getClass().getName() : e.getMessage());
        }
        return values;
    }

    public static String applicationVersion() {
        Package pkg = DaemonErpLauncher.class.getPackage();
        String version = pkg == null ? null : pkg.getImplementationVersion();
        return (version == null || version.isBlank()) ? DEFAULT_VERSION : version;
    }

    private static void configureMacOsApplicationName() {
        if (System.getProperty("os.name", "").toLowerCase().contains("mac")) {
            // 必须在 AWT 初始化之前设置，用于 Dock 菜单名称。
            System.setProperty("apple.awt.application.name", APP_NAME);
            System.setProperty("apple.laf.useScreenMenuBar", "true");
        }
    }

    private static void appendStartupLog(Path workingDir, List<String> report) {
        Path logDir = workingDir.resolve("logs");
        Path logFile = logDir.resolve("daemon-erp-startup.log");
        try {
            Files.createDirectories(logDir);
            StringBuilder sb = new StringBuilder();
            sb.append("===== ").append(LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
                    .append(" =====").append(System.lineSeparator());
            for (String line : report) {
                sb.append(line).append(System.lineSeparator());
            }
            Files.writeString(logFile, sb.toString(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            System.err.println("[DaemonERP] 无法写入启动日志 " + logFile + ": " + e.getMessage());
        }
    }

    private static String runtimeDirectories(Path workingDir) {
        String[] names = {"data", "images", "jasper", "edi", "conf", "logs", "temp"};
        StringBuilder sb = new StringBuilder();
        for (String name : names) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(name).append(Files.isDirectory(workingDir.resolve(name)) ? "=OK" : "=缺失");
        }
        return sb.toString();
    }

    private static String valueOrUnknown(String value) {
        return (value == null || value.isBlank()) ? "(未配置)" : value;
    }

    private static boolean hasClassResource(String name) {
        ClassLoader loader = DaemonErpLauncher.class.getClassLoader();
        return loader != null && loader.getResource(name) != null;
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024) {
            return String.format(java.util.Locale.ROOT, "%.1f KB", kb);
        }
        return String.format(java.util.Locale.ROOT, "%.1f MB", kb / 1024.0);
    }

    private static boolean hasArg(String[] args, String expected) {
        return args != null && Arrays.asList(args).contains(expected);
    }

    private static String[] filterOut(String[] args, String token) {
        if (args == null || args.length == 0) {
            return new String[0];
        }
        return Arrays.stream(args).filter(a -> !token.equals(a)).toArray(String[]::new);
    }
}
