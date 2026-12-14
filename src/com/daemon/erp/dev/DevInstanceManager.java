/*
 * DaemonERP 安全开发实例管理器。
 *
 * 职责：
 *  - init   : 从 sf 模板创建开发实例；已有实例或已有数据库时拒绝覆盖。
 *  - reset  : 先备份再重建；必须显式确认，且只允许操作带标记文件的 DaemonERP 实例。
 *  - verify : 对实例执行 SQLite 完整性检查与基础数据校验。
 *  - info   : 输出实例、配置和数据库位置。
 *
 * 本类不参与 Swing 桌面程序运行，只由 scripts/dev 下的脚本或测试调用。
 */
package com.daemon.erp.dev;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

public final class DevInstanceManager {

    public static final String MARKER_FILE = ".daemon-erp-instance";
    public static final String DEFAULT_LANGUAGE = "en";
    public static final Set<String> SUPPORTED_LANGUAGES =
            Set.of("en", "zh", "de", "fr", "es", "it", "ro", "tr", "ar");

    private static final List<String> RUNTIME_DIRS = List.of(
            "data", "images", "jasper", "zebra", "edi", "conf",
            "attachments", "logs", "temp", "custom", "patches");

    private static final List<String> REQUIRED_TABLES = List.of(
            "user_mstr", "menu_mstr", "menu_tree", "perm_mstr",
            "site_mstr", "item_mstr", "ov_ctrl");

    private static final Map<String, String> COUNTRY_BY_LANGUAGE = Map.of(
            "en", "US",
            "zh", "CN",
            "de", "DE",
            "fr", "FR",
            "es", "ES",
            "it", "IT",
            "ro", "RO",
            "tr", "TR",
            "ar", "SA");

    private DevInstanceManager() {
    }

    // ------------------------------------------------------------------
    // 公开 API（供脚本和测试调用）
    // ------------------------------------------------------------------

    public static Path defaultProjectRoot() {
        String prop = System.getProperty("daemon.erp.root");
        if (prop != null && !prop.isBlank()) {
            return Paths.get(prop).toAbsolutePath().normalize();
        }
        String env = System.getenv("DAEMON_ERP_ROOT");
        if (env != null && !env.isBlank()) {
            return Paths.get(env).toAbsolutePath().normalize();
        }
        try {
            Path location = Paths.get(DevInstanceManager.class.getProtectionDomain()
                    .getCodeSource().getLocation().toURI()).toAbsolutePath().normalize();
            if (Files.isDirectory(location) && "classes".equals(String.valueOf(location.getFileName()))
                    && location.getParent() != null && "target".equals(String.valueOf(location.getParent().getFileName()))) {
                return location.getParent().getParent();
            }
            if (Files.isRegularFile(location) && location.getFileName().toString().endsWith(".jar")
                    && location.getParent() != null && "target".equals(String.valueOf(location.getParent().getFileName()))) {
                return location.getParent().getParent();
            }
        } catch (Exception ignored) {
            // 回退到当前目录
        }
        return Paths.get("").toAbsolutePath().normalize();
    }

    public static Path defaultTemplateDir(Path projectRoot) {
        return projectRoot.resolve("sf").toAbsolutePath().normalize();
    }

    public static Path defaultInstanceDir(Path projectRoot) {
        return projectRoot.resolve("dev").resolve("instance").toAbsolutePath().normalize();
    }

    public static Path defaultBackupDir(Path projectRoot) {
        return projectRoot.resolve("dev").resolve("backups").toAbsolutePath().normalize();
    }

    /**
     * 首次初始化开发实例。实例目录已存在且非空时抛出 InstanceExistsException，绝不静默覆盖。
     */
    public static void initialize(Path templateDir, Path instanceDir, String language) throws IOException {
        Path template = templateDir.toAbsolutePath().normalize();
        Path instance = instanceDir.toAbsolutePath().normalize();
        String lang = normalizeLanguage(language);

        Path languageData = template.resolve("data").resolve(lang);
        Path templateDb = languageData.resolve("bsdb.db");
        if (!Files.isDirectory(template.resolve("data"))) {
            throw new IOException("模板目录缺少 data: " + template.resolve("data"));
        }
        if (!Files.isRegularFile(templateDb)) {
            throw new IOException("模板缺少语言数据库: " + templateDb + "，支持的语言: " + SUPPORTED_LANGUAGES);
        }

        if (Files.exists(instance)) {
            if (!Files.isDirectory(instance)) {
                throw new InstanceExistsException("实例路径已存在且不是目录: " + instance);
            }
            if (isDaemonInstance(instance) || containsDatabase(instance)) {
                throw new InstanceExistsException("实例已存在，拒绝覆盖: " + instance
                        + "。如需重建，请使用 reset（会先备份）。");
            }
            if (!isEmptyDirectory(instance)) {
                throw new InstanceExistsException("实例目录非空，拒绝覆盖: " + instance
                        + "。如需重建，请使用 reset（会先备份）。");
            }
        } else {
            Files.createDirectories(instance);
        }

        copyDirectory(template.resolve("data"), instance.resolve("data"));
        for (String dir : RUNTIME_DIRS) {
            if ("data".equals(dir)) {
                continue;
            }
            Path source = template.resolve(dir);
            Path target = instance.resolve(dir);
            Files.createDirectories(target);
            if (Files.isDirectory(source)) {
                copyDirectory(source, target);
            }
        }

        copyOptionalFile(template.resolve("bslogging.properties"), instance.resolve("bslogging.properties"));
        copyOptionalFile(template.getParent().resolve("scripts").resolve(".patch"), instance.resolve(".patch"));

        writeConfig(instance, lang);
        writeMarker(instance, template, lang);

        ValidationResult result = validate(instance);
        if (!result.valid()) {
            throw new IOException("实例初始化后校验失败: " + result.problems() + " 缺失表: " + result.missingTables());
        }
    }

    /**
     * 备份并重建实例。confirmed 必须为 true，否则抛出 ConfirmationRequiredException。
     *
     * @return 备份目录
     */
    public static Path reset(Path templateDir, Path instanceDir, Path backupDir,
                             String language, boolean confirmed) throws IOException {
        if (!confirmed) {
            throw new ConfirmationRequiredException("重置操作需要显式确认（脚本参数 --yes 或交互输入 yes）");
        }
        Path instance = instanceDir.toAbsolutePath().normalize();
        if (!Files.isDirectory(instance)) {
            throw new IOException("实例不存在，无法重置: " + instance + "。首次创建请使用 init。");
        }
        if (!isDaemonInstance(instance)) {
            throw new UnsafeInstanceException("拒绝重置: " + instance + " 缺少 " + MARKER_FILE
                    + " 标记，不是 DaemonERP 开发实例。");
        }
        String lang = (language == null || language.isBlank()) ? readLanguage(instance) : normalizeLanguage(language);
        Path backup = backup(instance, backupDir);
        deleteRecursively(instance);
        try {
            initialize(templateDir, instance, lang);
        } catch (IOException e) {
            throw new IOException("重置失败，原实例已备份到 " + backup, e);
        }
        return backup;
    }

    /**
     * 备份实例目录，返回备份路径。
     */
    public static Path backup(Path instanceDir, Path backupDir) throws IOException {
        Path instance = instanceDir.toAbsolutePath().normalize();
        if (!Files.isDirectory(instance)) {
            throw new IOException("实例不存在，无法备份: " + instance);
        }
        Path backups = backupDir.toAbsolutePath().normalize();
        Files.createDirectories(backups);
        String base = instance.getFileName() + "-"
                + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT));
        Path target = backups.resolve(base);
        int suffix = 1;
        while (Files.exists(target)) {
            target = backups.resolve(base + "-" + suffix++);
        }
        copyDirectory(instance, target);
        if (!Files.isRegularFile(target.resolve(MARKER_FILE))) {
            throw new IOException("备份校验失败，目标目录缺少标记文件: " + target);
        }
        return target;
    }

    /**
     * 只读校验实例。不会创建或修改任何文件。
     */
    public static ValidationResult validate(Path instanceDir) {
        Path instance = instanceDir.toAbsolutePath().normalize();
        Path configFile = instance.resolve("bs.cfg");
        List<String> problems = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        List<String> missingTables = new ArrayList<>();

        if (!Files.isRegularFile(configFile)) {
            problems.add("缺少 bs.cfg");
            return new ValidationResult(instance, null, "", "", false, false, false,
                    0, 0, 0, 0, 0, 0, 0, 0, "", missingTables, problems, notes);
        }

        Map<String, String> cfg = readConfig(configFile);
        String dbType = cfg.getOrDefault("DBTYPE", "");
        String language = cfg.getOrDefault("LANGUAGE", "");
        boolean configOk = true;
        for (String key : List.of("DBTYPE", "DB", "USER", "PASS", "DRIVER", "LANGUAGE", "COUNTRY", "IP", "PORT")) {
            if (cfg.getOrDefault(key, "").isBlank()) {
                configOk = false;
                problems.add("bs.cfg 缺少配置项: " + key);
            }
        }

        if (!"sqlite".equalsIgnoreCase(dbType)) {
            if (!dbType.isBlank()) {
                notes.add("数据库类型为 " + dbType + "，本阶段仅校验配置，未执行连接验证");
            }
            return new ValidationResult(instance, null, dbType, language, configOk, false, false,
                    0, 0, 0, 0, 0, 0, 0, 0, "", missingTables, problems, notes);
        }

        String dbValue = cfg.getOrDefault("DB", "");
        if (dbValue.isBlank()) {
            problems.add("SQLite 数据库路径为空");
            return new ValidationResult(instance, null, dbType, language, configOk, false, false,
                    0, 0, 0, 0, 0, 0, 0, 0, "", missingTables, problems, notes);
        }

        Path dbFile;
        try {
            dbFile = instance.resolve(dbValue).normalize();
        } catch (Exception e) {
            problems.add("无效的 SQLite 数据库路径: " + dbValue);
            return new ValidationResult(instance, null, dbType, language, configOk, false, false,
                    0, 0, 0, 0, 0, 0, 0, 0, "", missingTables, problems, notes);
        }
        if (!dbFile.startsWith(instance)) {
            problems.add("SQLite 数据库路径越出实例目录: " + dbValue);
            return new ValidationResult(instance, dbFile, dbType, language, configOk, false, false,
                    0, 0, 0, 0, 0, 0, 0, 0, "", missingTables, problems, notes);
        }
        if (!Files.isRegularFile(dbFile)) {
            problems.add("SQLite 数据库文件不存在: " + dbFile);
            return new ValidationResult(instance, dbFile, dbType, language, configOk, false, false,
                    0, 0, 0, 0, 0, 0, 0, 0, "", missingTables, problems, notes);
        }

        boolean integrityOk = false;
        boolean adminPresent = false;
        int userCount = 0;
        int menuCount = 0;
        int menuTreeCount = 0;
        int permCount = 0;
        int siteCount = 0;
        int itemCount = 0;
        int wcCount = 0;
        int whCount = 0;
        String ovVersion = "";

        try {
            Class.forName("org.sqlite.JDBC");
            try (Connection con = DriverManager.getConnection(sqliteUrl(dbFile))) {
                integrityOk = "ok".equalsIgnoreCase(integrityCheck(con));
                if (!integrityOk) {
                    problems.add("SQLite PRAGMA integrity_check 未返回 ok");
                }
                for (String table : REQUIRED_TABLES) {
                    if (!tableExists(con, table)) {
                        missingTables.add(table);
                    }
                }
                if (missingTables.isEmpty()) {
                    userCount = count(con, "user_mstr");
                    menuCount = count(con, "menu_mstr");
                    menuTreeCount = count(con, "menu_tree");
                    permCount = count(con, "perm_mstr");
                    siteCount = count(con, "site_mstr");
                    itemCount = count(con, "item_mstr");
                    wcCount = tableExists(con, "wc_mstr") ? count(con, "wc_mstr") : 0;
                    whCount = tableExists(con, "wh_mstr") ? count(con, "wh_mstr") : 0;
                    adminPresent = countWhere(con, "user_mstr", "user_id = 'admin'") > 0;
                    ovVersion = scalar(con, "select ov_version from ov_ctrl limit 1");
                }
            }
        } catch (ClassNotFoundException e) {
            problems.add("未找到 SQLite JDBC 驱动 org.sqlite.JDBC");
        } catch (SQLException e) {
            problems.add("SQLite 连接或校验失败: " + e.getMessage());
        }

        if (!adminPresent) {
            problems.add("未找到内置管理员用户 admin");
        }
        if (menuCount <= 0) {
            problems.add("menu_mstr 无菜单数据");
        }
        if (permCount <= 0) {
            problems.add("perm_mstr 无权限数据");
        }
        if (siteCount <= 0) {
            problems.add("site_mstr 无组织/站点数据");
        }

        return new ValidationResult(instance, dbFile, dbType, language, configOk, integrityOk,
                adminPresent, userCount, menuCount, menuTreeCount, permCount, siteCount,
                itemCount, wcCount, whCount, ovVersion, missingTables, problems, notes);
    }

    public static boolean isDaemonInstance(Path instanceDir) {
        Path instance = instanceDir.toAbsolutePath().normalize();
        return Files.isRegularFile(instance.resolve(MARKER_FILE));
    }

    public static String readLanguage(Path instanceDir) {
        Path instance = instanceDir.toAbsolutePath().normalize();
        Map<String, String> cfg = readConfig(instance.resolve("bs.cfg"));
        String lang = cfg.get("LANGUAGE");
        if (lang != null && !lang.isBlank()) {
            return lang;
        }
        Properties marker = readMarker(instance);
        return marker.getProperty("language", DEFAULT_LANGUAGE);
    }

    public static String countryForLanguage(String language) {
        return COUNTRY_BY_LANGUAGE.getOrDefault(normalizeLanguage(language), "US");
    }

    // ------------------------------------------------------------------
    // CLI
    // ------------------------------------------------------------------

    public static void main(String[] args) {
        if (args.length == 0 || "--help".equals(args[0]) || "-h".equals(args[0])) {
            printUsage();
            return;
        }
        String command = args[0];
        Map<String, String> options;
        try {
            options = parseOptions(args, 1);
        } catch (IllegalArgumentException e) {
            System.err.println("[错误] " + e.getMessage());
            printUsage();
            System.exit(2);
            return;
        }

        Path root = options.containsKey("root")
                ? Paths.get(options.get("root")).toAbsolutePath().normalize()
                : defaultProjectRoot();
        Path template = options.containsKey("template")
                ? Paths.get(options.get("template")).toAbsolutePath().normalize()
                : defaultTemplateDir(root);
        Path instance = options.containsKey("instance")
                ? Paths.get(options.get("instance")).toAbsolutePath().normalize()
                : defaultInstanceDir(root);
        Path backups = defaultBackupDir(root);
        String language = options.getOrDefault("lang", DEFAULT_LANGUAGE);
        boolean yes = options.containsKey("yes");

        try {
            int code = switch (command) {
                case "init" -> cmdInit(template, instance, language);
                case "reset" -> cmdReset(template, instance, backups, language, yes);
                case "verify" -> cmdVerify(instance);
                case "info" -> cmdInfo(instance);
                default -> {
                    System.err.println("[错误] 未知命令: " + command);
                    printUsage();
                    yield 2;
                }
            };
            System.exit(code);
        } catch (InstanceExistsException e) {
            System.err.println("[拒绝] " + e.getMessage());
            System.exit(3);
        } catch (UnsafeInstanceException e) {
            System.err.println("[拒绝] " + e.getMessage());
            System.exit(3);
        } catch (ConfirmationRequiredException e) {
            System.err.println("[拒绝] " + e.getMessage());
            System.exit(3);
        } catch (IOException e) {
            System.err.println("[错误] " + e.getMessage());
            System.exit(1);
        } catch (IllegalArgumentException e) {
            System.err.println("[错误] " + e.getMessage());
            System.exit(2);
        }
    }

    private static int cmdInit(Path template, Path instance, String language) throws IOException {
        initialize(template, instance, language);
        System.out.println("[OK] 开发实例已创建");
        System.out.println("  实例目录: " + instance);
        System.out.println("  模板目录: " + template);
        System.out.println("  语言/国家: " + normalizeLanguage(language) + "/" + countryForLanguage(language));
        printValidation(validate(instance));
        System.out.println("  默认管理员: admin / admin（模板初始口令，首次登录后请立即修改）");
        return 0;
    }

    private static int cmdReset(Path template, Path instance, Path backups,
                                String language, boolean yes) throws IOException {
        if (!Files.isDirectory(instance)) {
            System.err.println("[错误] 实例不存在: " + instance + "，首次创建请使用 init。");
            return 1;
        }
        if (!isDaemonInstance(instance)) {
            System.err.println("[拒绝] " + instance + " 缺少 " + MARKER_FILE + " 标记，不是 DaemonERP 开发实例。");
            return 3;
        }
        if (!yes && !confirmReset(instance)) {
            System.out.println("[取消] 未执行重置。");
            return 3;
        }
        String effectiveLanguage = language;
        if (effectiveLanguage == null || effectiveLanguage.isBlank()) {
            effectiveLanguage = readLanguage(instance);
        }
        Path backup = reset(template, instance, backups, effectiveLanguage, true);
        System.out.println("[OK] 实例已重置");
        System.out.println("  备份目录: " + backup);
        printValidation(validate(instance));
        return 0;
    }

    private static int cmdVerify(Path instance) {
        ValidationResult result = validate(instance);
        printValidation(result);
        return result.valid() ? 0 : 1;
    }

    private static int cmdInfo(Path instance) {
        System.out.println("实例目录: " + instance);
        System.out.println("标记文件: " + (isDaemonInstance(instance) ? "存在" : "缺失"));
        if (Files.isRegularFile(instance.resolve("bs.cfg"))) {
            Map<String, String> cfg = readConfig(instance.resolve("bs.cfg"));
            System.out.println("数据库类型: " + cfg.getOrDefault("DBTYPE", "(未配置)"));
            System.out.println("数据库: " + cfg.getOrDefault("DB", "(未配置)"));
            System.out.println("语言/国家: " + cfg.getOrDefault("LANGUAGE", "?") + "/"
                    + cfg.getOrDefault("COUNTRY", "?"));
        } else {
            System.out.println("bs.cfg: 缺失");
        }
        printValidation(validate(instance));
        return 0;
    }

    private static void printValidation(ValidationResult r) {
        System.out.println("  数据库文件: " + (r.databaseFile() == null ? "(未解析)" : r.databaseFile()));
        System.out.println("  校验结果: " + (r.valid() ? "通过" : "失败"));
        if ("sqlite".equalsIgnoreCase(r.databaseType())) {
            System.out.println("  完整性检查: " + (r.integrityOk() ? "ok" : "失败"));
            System.out.println("  基础数据: users=" + r.userCount()
                    + ", menus=" + r.menuCount()
                    + ", menu_tree=" + r.menuTreeCount()
                    + ", perms=" + r.permissionCount()
                    + ", sites=" + r.siteCount()
                    + ", items=" + r.itemCount()
                    + ", work_centers=" + r.workCenterCount()
                    + ", warehouses=" + r.warehouseCount());
            System.out.println("  上游兼容版本: " + (r.upstreamVersion().isBlank() ? "(未知)" : r.upstreamVersion()));
        }
        if (!r.missingTables().isEmpty()) {
            System.out.println("  缺失表: " + r.missingTables());
        }
        for (String problem : r.problems()) {
            System.out.println("  问题: " + problem);
        }
        for (String note : r.notes()) {
            System.out.println("  说明: " + note);
        }
    }

    private static boolean confirmReset(Path instance) {
        java.io.Console console = System.console();
        if (console == null) {
            System.err.println("[拒绝] 当前为非交互环境，重置必须显式传入 --yes。");
            return false;
        }
        String answer = console.readLine("将备份并重建实例 %s。输入 yes 继续: ", instance);
        return answer != null && "yes".equalsIgnoreCase(answer.trim());
    }

    private static Map<String, String> parseOptions(String[] args, int from) {
        Map<String, String> options = new HashMap<>();
        for (int i = from; i < args.length; i++) {
            String arg = args[i];
            switch (arg) {
                case "--lang" -> options.put("lang", requireValue(args, ++i, arg));
                case "--instance" -> options.put("instance", requireValue(args, ++i, arg));
                case "--template" -> options.put("template", requireValue(args, ++i, arg));
                case "--root" -> options.put("root", requireValue(args, ++i, arg));
                case "--yes" -> options.put("yes", "true");
                case "--help", "-h" -> {
                    printUsage();
                    System.exit(0);
                }
                default -> throw new IllegalArgumentException("未知参数: " + arg);
            }
        }
        return options;
    }

    private static String requireValue(String[] args, int index, String option) {
        if (index >= args.length || args[index].startsWith("--")) {
            throw new IllegalArgumentException("参数 " + option + " 缺少取值");
        }
        return args[index];
    }

    private static void printUsage() {
        System.out.println("""
                DaemonERP 开发实例管理器

                用法:
                  init   [--lang en|zh|de|fr|es|it|ro|tr|ar] [--instance DIR] [--template DIR] [--root DIR]
                  reset  [--lang LANG] [--instance DIR] [--yes]
                  verify [--instance DIR]
                  info   [--instance DIR]

                说明:
                  init   首次从 sf 模板创建开发实例；实例已存在时拒绝覆盖。
                  reset  先备份到 dev/backups，再重建实例；必须带 --yes 或在终端输入 yes。
                  verify 执行 SQLite integrity_check，并校验用户、菜单、权限、组织等基础数据。
                  info   输出实例、配置与数据库位置。

                默认路径:
                  root     = 工程根目录（可通过 -Ddaemon.erp.root 覆盖）
                  template = <root>/sf
                  instance = <root>/dev/instance
                  backups  = <root>/dev/backups
                """);
    }

    // ------------------------------------------------------------------
    // 内部实现
    // ------------------------------------------------------------------

    private static void writeConfig(Path instance, String language) throws IOException {
        String country = countryForLanguage(language);
        String content = String.join("\n",
                "DBTYPE=sqlite",
                "DB=data/" + language + "/bsdb.db",
                "USER=bs_user",
                "PASS=bspasswd",
                "IP=localhost",
                "PORT=3306",
                "DRIVER=org.sqlite.JDBC",
                "LANGUAGE=" + language,
                "COUNTRY=" + country,
                "") + "\n";
        Files.writeString(instance.resolve("bs.cfg"), content, StandardCharsets.UTF_8);
    }

    private static void writeMarker(Path instance, Path template, String language) throws IOException {
        String content = "version=1\n"
                + "created=" + LocalDateTime.now() + "\n"
                + "language=" + language + "\n"
                + "template=" + template + "\n";
        Files.writeString(instance.resolve(MARKER_FILE), content, StandardCharsets.UTF_8);
    }

    private static Properties readMarker(Path instance) {
        Properties properties = new Properties();
        Path marker = instance.resolve(MARKER_FILE);
        if (Files.isRegularFile(marker)) {
            try (var in = Files.newInputStream(marker)) {
                properties.load(in);
            } catch (IOException ignored) {
                // 标记文件损坏时回退默认语言
            }
        }
        return properties;
    }

    private static Map<String, String> readConfig(Path configFile) {
        Map<String, String> values = new LinkedHashMap<>();
        if (!Files.isRegularFile(configFile)) {
            return values;
        }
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
        } catch (IOException ignored) {
            // 校验结果会报告缺少配置
        }
        return values;
    }

    private static String normalizeLanguage(String language) {
        String lang = (language == null || language.isBlank()) ? DEFAULT_LANGUAGE : language.trim().toLowerCase(Locale.ROOT);
        if (!SUPPORTED_LANGUAGES.contains(lang)) {
            throw new IllegalArgumentException("不支持的语言: " + language + "，可选: " + SUPPORTED_LANGUAGES);
        }
        return lang;
    }

    private static boolean containsDatabase(Path instance) {
        Path data = instance.resolve("data");
        if (!Files.isDirectory(data)) {
            return false;
        }
        try (var stream = Files.walk(data, 2)) {
            return stream.anyMatch(p -> "bsdb.db".equals(String.valueOf(p.getFileName()))
                    && Files.isRegularFile(p));
        } catch (IOException e) {
            return false;
        }
    }

    private static boolean isEmptyDirectory(Path dir) throws IOException {
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            return !stream.iterator().hasNext();
        }
    }

    private static void copyDirectory(Path source, Path target) throws IOException {
        if (!Files.isDirectory(source)) {
            return;
        }
        Files.walkFileTree(source, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Files.createDirectories(target.resolve(source.relativize(dir)));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.copy(file, target.resolve(source.relativize(file)));
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void copyOptionalFile(Path source, Path target) throws IOException {
        if (Files.isRegularFile(source)) {
            Files.copy(source, target);
        }
    }

    private static void deleteRecursively(Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                if (exc != null) {
                    throw exc;
                }
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static String sqliteUrl(Path dbFile) {
        return "jdbc:sqlite:" + dbFile.toAbsolutePath().toString().replace('\\', '/');
    }

    private static String integrityCheck(Connection con) throws SQLException {
        StringBuilder sb = new StringBuilder();
        try (Statement st = con.createStatement(); ResultSet rs = st.executeQuery("PRAGMA integrity_check;")) {
            while (rs.next()) {
                if (sb.length() > 0) {
                    sb.append(';');
                }
                sb.append(rs.getString(1));
            }
        }
        return sb.toString();
    }

    private static boolean tableExists(Connection con, String table) throws SQLException {
        try (PreparedStatement ps = con.prepareStatement(
                "select name from sqlite_master where type = 'table' and name = ?")) {
            ps.setString(1, table);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static int count(Connection con, String table) throws SQLException {
        try (Statement st = con.createStatement(); ResultSet rs = st.executeQuery("select count(*) from " + table)) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    private static int countWhere(Connection con, String table, String where) throws SQLException {
        try (Statement st = con.createStatement();
             ResultSet rs = st.executeQuery("select count(*) from " + table + " where " + where)) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    private static String scalar(Connection con, String sql) throws SQLException {
        try (Statement st = con.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            return rs.next() ? rs.getString(1) : "";
        }
    }

    // ------------------------------------------------------------------
    // 结果与异常类型
    // ------------------------------------------------------------------

    public record ValidationResult(
            Path instanceDir,
            Path databaseFile,
            String databaseType,
            String language,
            boolean configurationOk,
            boolean integrityOk,
            boolean adminUserPresent,
            int userCount,
            int menuCount,
            int menuTreeCount,
            int permissionCount,
            int siteCount,
            int itemCount,
            int workCenterCount,
            int warehouseCount,
            String upstreamVersion,
            List<String> missingTables,
            List<String> problems,
            List<String> notes) {

        public ValidationResult {
            missingTables = List.copyOf(missingTables);
            problems = List.copyOf(problems);
            notes = List.copyOf(notes);
        }

        public boolean valid() {
            if (!configurationOk || !problems.isEmpty() || !missingTables.isEmpty()) {
                return false;
            }
            if ("sqlite".equalsIgnoreCase(databaseType)) {
                return integrityOk && adminUserPresent
                        && menuCount > 0 && permissionCount > 0 && siteCount > 0;
            }
            return true;
        }
    }

    public static class InstanceExistsException extends IOException {
        public InstanceExistsException(String message) {
            super(message);
        }
    }

    public static class ConfirmationRequiredException extends IOException {
        public ConfirmationRequiredException(String message) {
            super(message);
        }
    }

    public static class UnsafeInstanceException extends IOException {
        public UnsafeInstanceException(String message) {
            super(message);
        }
    }
}
