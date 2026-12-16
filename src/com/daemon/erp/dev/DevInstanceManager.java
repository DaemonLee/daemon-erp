/*
 * DaemonERP 安全开发实例管理器。
 *
 * 职责：
 *  - init   : 从 sf 模板创建开发实例；已有实例或已有数据库时拒绝覆盖。
 *  - reset  : 先取得实例锁、检查数据库安全状态并做一致性备份，再在临时目录中初始化，
 *             校验通过后用目录移动替换旧实例；失败时保留或恢复原实例。
 *  - verify : 对实例执行数据库类型、连接、完整性与基础数据校验。
 *  - info   : 输出实例、配置和数据库位置。
 *
 * 互斥保护：
 *  - 实例锁文件位于稳定的锁目录（默认 <root>/dev/locks），以实例标记文件中的 id 命名；
 *    实例目录被重置或移动时锁身份不变。
 *  - 正常启动程序由 DaemonErpLauncher 获取运行锁，退出时释放；异常退出由操作系统释放。
 *  - 实例锁只能约束遵循该协议的程序；外部 SQLite 客户端通过 SQLite 锁/事务状态检查补充识别，
 *    但无法证明未遵循协议的外部进程从未访问数据库。
 *
 * 本类不参与 Swing 桌面程序运行，只由 scripts/dev 下的脚本、DaemonErpLauncher 或测试调用。
 */
package com.daemon.erp.dev;

import org.sqlite.SQLiteConfig;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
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
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

public final class DevInstanceManager {

    public static final String MARKER_FILE = ".daemon-erp-instance";
    public static final String DEFAULT_LANGUAGE = "en";
    public static final Set<String> SUPPORTED_LANGUAGES =
            Set.of("en", "zh", "de", "fr", "es", "it", "ro", "tr", "ar");
    public static final Set<String> SUPPORTED_DB_TYPES = Set.of("sqlite", "mysql");

    private static final String LOCK_DIR_PROPERTY = "daemon.erp.lock.dir";
    private static final String BACKUP_TEMP_PREFIX = ".daemon-erp-backup-";
    private static final String INIT_TEMP_PREFIX = ".daemon-erp-init-";
    private static final String ROLLBACK_PREFIX = ".daemon-erp-old-";

    private static final List<String> RUNTIME_DIRS = List.of(
            "data", "images", "jasper", "zebra", "edi", "conf",
            "attachments", "logs", "temp", "custom", "patches");

    private static final List<String> REQUIRED_BACKUP_DIRS = List.of(
            "data", "images", "jasper", "edi", "conf");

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
     * 尝试获取实例互斥锁。非阻塞；返回的锁对象 held() 为 false 表示实例正被占用。
     * 锁文件路径由实例标记中的稳定 id 决定，不放在实例目录内，重置替换实例后仍然有效。
     */
    public static InstanceLock tryAcquireLock(Path instanceDir) throws IOException {
        Path instance = instanceDir.toAbsolutePath().normalize();
        Path lockDir = lockRoot(instance);
        Files.createDirectories(lockDir);
        Path lockFile = lockDir.resolve(instanceToken(instance) + ".lock");
        FileChannel channel = FileChannel.open(lockFile,
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock lock;
        try {
            lock = channel.tryLock();
        } catch (OverlappingFileLockException e) {
            lock = null;
        }
        if (lock == null) {
            channel.close();
            return new InstanceLock(null, null, lockFile);
        }
        try {
            channel.truncate(0);
            channel.write(StandardCharsets.UTF_8.encode(
                    "pid=" + ProcessHandle.current().pid() + "\n"
                            + "instance=" + instance + "\n"
                            + "time=" + LocalDateTime.now() + "\n"));
            channel.force(true);
        } catch (IOException e) {
            lock.release();
            channel.close();
            throw e;
        }
        return new InstanceLock(channel, lock, lockFile);
    }

    /**
     * 首次初始化开发实例。实例目录已存在且非空时抛出 InstanceExistsException，绝不静默覆盖。
     */
    public static void initialize(Path templateDir, Path instanceDir, String language) throws IOException {
        Path template = requireTemplate(templateDir);
        Path instance = instanceDir.toAbsolutePath().normalize();
        ensureNotOverlapping(template, instance, "模板目录", "实例目录");
        String lang = normalizeLanguage(language);

        try (InstanceLock lock = tryAcquireLock(instance)) {
            if (!lock.held()) {
                throw new InstanceBusyException("实例正在运行或正在被其他操作占用，拒绝初始化: " + instance);
            }
            initializeInternal(template, instance, lang, UUID.randomUUID().toString());
        }
    }

    /**
     * 备份并重建实例。confirmed 必须为 true，否则抛出 ConfirmationRequiredException。
     * language 为空时保留原实例语言；显式指定时切换语言。
     *
     * @return 备份目录
     */
    public static Path reset(Path templateDir, Path instanceDir, Path backupDir,
                             String language, boolean confirmed) throws IOException {
        if (!confirmed) {
            throw new ConfirmationRequiredException("重置操作需要显式确认（脚本参数 --yes 或交互输入 yes）");
        }
        Path instance = requireWritableInstance(instanceDir);
        Path template = requireTemplate(templateDir);
        Path backups = backupDir.toAbsolutePath().normalize();
        ensureResetPaths(template, instance, backups);

        String lang = (language == null || language.isBlank())
                ? normalizeLanguage(readLanguage(instance))
                : normalizeLanguage(language);
        String instanceId = readMarkerId(instance);
        if (instanceId == null || instanceId.isBlank()) {
            instanceId = sha256Hex(instance.toString());
        }

        try (InstanceLock lock = tryAcquireLock(instance)) {
            if (!lock.held()) {
                throw new InstanceBusyException("实例正在运行或正在被其他操作占用，拒绝重置: " + instance);
            }

            requireDatabaseIdle(instance);

            Path backup = backupLocked(instance, backups);
            Path prepared = instance.getParent().resolve(INIT_TEMP_PREFIX + UUID.randomUUID());
            try {
                initializeInternal(template, prepared, lang, instanceId);
                ValidationResult preparedResult = validate(prepared);
                if (!preparedResult.valid()) {
                    throw new IOException("新实例校验失败: " + preparedResult.problems()
                            + " 缺失表: " + preparedResult.missingTables());
                }
                installPreparedInstance(prepared, instance);
            } catch (IOException e) {
                deleteRecursivelyQuietly(prepared);
                throw new IOException("重置失败，原实例已保留。诊断备份: " + backup, e);
            }
            return backup;
        }
    }

    /**
     * 备份实例目录，返回备份路径。备份期间持有实例锁，数据库使用 SQLite 一致快照。
     */
    public static Path backup(Path instanceDir, Path backupDir) throws IOException {
        Path instance = instanceDir.toAbsolutePath().normalize();
        if (!Files.isDirectory(instance)) {
            throw new IOException("实例不存在，无法备份: " + instance);
        }
        if (!isDaemonInstance(instance)) {
            throw new UnsafeInstanceException("拒绝备份: " + instance + " 缺少 " + MARKER_FILE
                    + " 标记，不是 DaemonERP 开发实例。");
        }
        Path backups = backupDir.toAbsolutePath().normalize();
        ensureNotOverlapping(instance, backups, "实例目录", "备份目录");

        try (InstanceLock lock = tryAcquireLock(instance)) {
            if (!lock.held()) {
                throw new InstanceBusyException("实例正在运行或正在被其他操作占用，拒绝备份: " + instance);
            }
            return backupLocked(instance, backups);
        }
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
            return invalidResult(instance, null, "", "", false, missingTables, problems, notes);
        }

        Map<String, String> cfg = readConfig(configFile);
        String dbTypeRaw = cfg.getOrDefault("DBTYPE", "").trim();
        String dbType = dbTypeRaw.toLowerCase(Locale.ROOT);
        String language = cfg.getOrDefault("LANGUAGE", "").trim();
        boolean configOk = true;
        for (String key : List.of("DBTYPE", "DB", "USER", "PASS", "DRIVER", "LANGUAGE", "COUNTRY", "IP", "PORT")) {
            if (cfg.getOrDefault(key, "").isBlank()) {
                configOk = false;
                problems.add("bs.cfg 缺少配置项: " + key);
            }
        }
        if (!language.isBlank() && !SUPPORTED_LANGUAGES.contains(language.toLowerCase(Locale.ROOT))) {
            configOk = false;
            problems.add("不支持的 LANGUAGE 配置: " + language + "，可选: " + SUPPORTED_LANGUAGES);
        }
        if (dbTypeRaw.isBlank()) {
            configOk = false;
            problems.add("bs.cfg 缺少有效的数据库类型 DBTYPE");
            return invalidResult(instance, null, dbTypeRaw, language, configOk, missingTables, problems, notes);
        }
        if (!SUPPORTED_DB_TYPES.contains(dbType)) {
            configOk = false;
            problems.add("不支持的数据库类型: " + dbTypeRaw + "，支持: " + SUPPORTED_DB_TYPES);
            return invalidResult(instance, null, dbTypeRaw, language, configOk, missingTables, problems, notes);
        }

        if ("mysql".equals(dbType)) {
            validateMysqlConfig(cfg, problems);
            if (configOk && problems.isEmpty()) {
                notes.add("数据库类型 mysql：配置检查通过，连接未验证（本阶段不执行实际连接）");
            }
            return invalidResult(instance, null, dbType, language, configOk, missingTables, problems, notes);
        }

        String driver = cfg.getOrDefault("DRIVER", "");
        if (!driver.isBlank() && !driver.toLowerCase(Locale.ROOT).contains("sqlite")) {
            problems.add("SQLite 配置的 DRIVER 不是 SQLite 驱动: " + driver);
        }

        String dbValue = cfg.getOrDefault("DB", "").trim();
        if (dbValue.isBlank()) {
            problems.add("SQLite 数据库路径为空");
            return invalidResult(instance, null, dbType, language, configOk, missingTables, problems, notes);
        }

        Path dbFile;
        try {
            dbFile = instance.resolve(dbValue).normalize();
        } catch (Exception e) {
            problems.add("无效的 SQLite 数据库路径: " + dbValue);
            return invalidResult(instance, null, dbType, language, configOk, missingTables, problems, notes);
        }
        if (!dbFile.startsWith(instance)) {
            problems.add("SQLite 数据库路径越出实例目录: " + dbValue);
            return invalidResult(instance, dbFile, dbType, language, configOk, missingTables, problems, notes);
        }
        if (!dbValue.replace('\\', '/').equals("data/" + language + "/bsdb.db")) {
            problems.add("SQLite 数据库路径与 LANGUAGE 不一致: DB=" + dbValue + ", LANGUAGE=" + language);
        }
        if (!Files.isRegularFile(dbFile)) {
            problems.add("SQLite 数据库文件不存在: " + dbFile);
            return invalidResult(instance, dbFile, dbType, language, configOk, missingTables, problems, notes);
        }
        try {
            Path realInstance = instance.toRealPath();
            Path realDb = dbFile.toRealPath();
            if (!realDb.startsWith(realInstance)) {
                problems.add("SQLite 数据库路径经符号链接越出实例目录: " + dbValue);
                return invalidResult(instance, dbFile, dbType, language, configOk, missingTables, problems, notes);
            }
        } catch (IOException e) {
            problems.add("无法解析 SQLite 数据库真实路径: " + e.getMessage());
            return invalidResult(instance, dbFile, dbType, language, configOk, missingTables, problems, notes);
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
            try (Connection con = openReadOnly(dbFile)) {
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
        String language = options.get("lang");
        boolean yes = options.containsKey("yes");
        if (options.containsKey("root")
                && (System.getProperty("daemon.erp.root") == null
                || System.getProperty("daemon.erp.root").isBlank())) {
            System.setProperty("daemon.erp.root", root.toString());
        }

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
        } catch (InstanceBusyException e) {
            System.err.println("[拒绝] " + e.getMessage());
            System.exit(4);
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
        String effective = normalizeLanguage(language);
        System.out.println("[OK] 开发实例已创建");
        System.out.println("  实例目录: " + instance);
        System.out.println("  模板目录: " + template);
        System.out.println("  语言/国家: " + effective + "/" + countryForLanguage(effective));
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
        Path backup = reset(template, instance, backups, language, true);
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
        } else if ("mysql".equalsIgnoreCase(r.databaseType())) {
            System.out.println("  连接验证: 未执行（仅校验 MySQL 配置）");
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
        if (index >= args.length || args[index].startsWith("--") || args[index].isBlank()) {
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
                         未指定 --lang 时保留原实例语言；显式指定时才切换语言。
                  verify 校验数据库类型与连接状态，执行 SQLite integrity_check，
                         并校验用户、菜单、权限、组织等基础数据。
                  info   输出实例、配置与数据库位置。

                退出码:
                  0 成功；1 校验或执行失败；2 参数错误；3 需要确认或实例不安全；4 实例正在运行或被占用。

                默认路径:
                  root     = 工程根目录（可通过 -Ddaemon.erp.root 覆盖）
                  template = <root>/sf
                  instance = <root>/dev/instance
                  backups  = <root>/dev/backups
                  locks    = <root>/dev/locks（可通过 -Ddaemon.erp.lock.dir 覆盖）
                """);
    }

    // ------------------------------------------------------------------
    // 内部实现
    // ------------------------------------------------------------------

    private static void initializeInternal(Path template, Path instance, String lang, String instanceId)
            throws IOException {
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
        writeMarker(instance, template, lang, instanceId);

        ValidationResult result = validate(instance);
        if (!result.valid()) {
            throw new IOException("实例初始化后校验失败: " + result.problems() + " 缺失表: " + result.missingTables());
        }
    }

    private static Path backupLocked(Path instance, Path backups) throws IOException {
        rejectSymlinks(instance);
        Files.createDirectories(backups);
        String base = instance.getFileName() + "-"
                + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT));
        Path target = uniquePath(backups, base);
        Path temp = backups.resolve(BACKUP_TEMP_PREFIX + base + "-" + UUID.randomUUID());
        Files.createDirectory(temp);
        try {
            copyForBackup(instance, temp);
            verifyBackup(instance, temp);
            moveAtomically(temp, target);
            return target;
        } catch (IOException e) {
            deleteRecursivelyQuietly(temp);
            throw new IOException("备份失败: " + e.getMessage(), e);
        }
    }

    private static Path uniquePath(Path directory, String base) {
        Path target = directory.resolve(base);
        int suffix = 1;
        while (Files.exists(target)) {
            target = directory.resolve(base + "-" + suffix++);
        }
        return target;
    }

    /**
     * 复制实例目录；SQLite 数据库使用 VACUUM INTO 生成一致性快照，跳过 WAL/SHM 等易失文件。
     */
    private static void copyForBackup(Path source, Path target) throws IOException {
        List<Path> databases = new ArrayList<>();
        Files.walkFileTree(source, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                if (Files.isSymbolicLink(dir)) {
                    throw new UnsafeInstanceException("实例目录包含符号链接，拒绝备份: " + dir);
                }
                Files.createDirectories(target.resolve(source.relativize(dir)));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (Files.isSymbolicLink(file)) {
                    throw new UnsafeInstanceException("实例目录包含符号链接，拒绝备份: " + file);
                }
                if (isSqliteSidecar(file)) {
                    return FileVisitResult.CONTINUE;
                }
                if (isSqliteDatabase(file)) {
                    databases.add(source.relativize(file));
                    return FileVisitResult.CONTINUE;
                }
                Files.copy(file, target.resolve(source.relativize(file)),
                        StandardCopyOption.COPY_ATTRIBUTES);
                return FileVisitResult.CONTINUE;
            }
        });
        for (Path relative : databases) {
            snapshotSqlite(source.resolve(relative), target.resolve(relative));
        }
    }

    private static void snapshotSqlite(Path source, Path target) throws IOException {
        Files.createDirectories(target.getParent());
        if (Files.exists(target)) {
            Files.delete(target);
        }
        String escaped = target.toAbsolutePath().toString().replace("'", "''");
        SQLiteConfig config = new SQLiteConfig();
        try (Connection con = DriverManager.getConnection(sqliteUrl(source), config.toProperties());
             Statement st = con.createStatement()) {
            st.execute("PRAGMA busy_timeout=0;");
            st.execute("VACUUM INTO '" + escaped + "'");
        } catch (SQLException e) {
            throw new IOException("SQLite 一致性备份失败: " + source + ": " + e.getMessage(), e);
        }
        requireIntegrity(target);
    }

    private static void verifyBackup(Path original, Path backup) throws IOException {
        if (!Files.isRegularFile(backup.resolve(MARKER_FILE))) {
            throw new IOException("备份校验失败，目标目录缺少标记文件: " + backup);
        }
        for (String dir : REQUIRED_BACKUP_DIRS) {
            if (!Files.isDirectory(backup.resolve(dir))) {
                throw new IOException("备份校验失败，缺少运行资源目录: " + backup.resolve(dir));
            }
        }
        ValidationResult result = validate(backup);
        if (!result.valid()) {
            throw new IOException("备份校验失败: " + result.problems()
                    + " 缺失表: " + result.missingTables());
        }
        List<Path> databases = new ArrayList<>();
        try (var stream = Files.walk(backup)) {
            stream.filter(Files::isRegularFile)
                    .filter(DevInstanceManager::isSqliteDatabase)
                    .forEach(databases::add);
        }
        for (Path db : databases) {
            requireIntegrity(db);
        }
        if (!readLanguage(original).equalsIgnoreCase(result.language())) {
            throw new IOException("备份校验失败，语言配置不一致: 原=" + readLanguage(original)
                    + ", 备份=" + result.language());
        }
        if (!Objects.equals(readMarkerId(original), readMarkerId(backup))) {
            throw new IOException("备份校验失败，实例 id 不一致");
        }
    }

    /**
     * 用目录移动替换实例。失败时尝试把旧实例移回原位置，保证原实例可继续使用。
     */
    static void installPreparedInstance(Path preparedDir, Path instanceDir) throws IOException {
        Path prepared = preparedDir.toAbsolutePath().normalize();
        Path instance = instanceDir.toAbsolutePath().normalize();
        Path rollback = instance.getParent().resolve(ROLLBACK_PREFIX + UUID.randomUUID());
        moveAtomically(instance, rollback);
        try {
            moveAtomically(prepared, instance);
        } catch (IOException installError) {
            try {
                moveAtomically(rollback, instance);
            } catch (IOException restoreError) {
                installError.addSuppressed(restoreError);
                throw new IOException("实例替换失败且自动恢复失败；原实例保留在 " + rollback, installError);
            }
            throw new IOException("实例替换失败，已恢复原实例", installError);
        }
        try {
            deleteRecursively(rollback);
        } catch (IOException e) {
            System.err.println("[警告] 新实例已就绪，但旧实例目录清理失败: " + rollback
                    + "（" + e.getMessage() + "）");
        }
    }

    private static void requireDatabaseIdle(Path instance) throws IOException {
        Map<String, String> cfg = readConfig(instance.resolve("bs.cfg"));
        String dbType = cfg.getOrDefault("DBTYPE", "").trim();
        if (!"sqlite".equalsIgnoreCase(dbType)) {
            throw new DatabaseBusyException("仅支持对 SQLite 开发实例执行重置，当前 DBTYPE=" + dbType);
        }
        Path dbFile = resolveDatabaseFile(instance, cfg);
        if (!Files.isRegularFile(dbFile)) {
            throw new IOException("数据库文件不存在，拒绝重置: " + dbFile);
        }
        SQLiteConfig config = new SQLiteConfig();
        try {
            Class.forName("org.sqlite.JDBC");
            try (Connection con = DriverManager.getConnection(sqliteUrl(dbFile), config.toProperties())) {
                try (Statement st = con.createStatement()) {
                    st.execute("PRAGMA busy_timeout=0;");
                }
                String journalMode = scalar(con, "PRAGMA journal_mode;");
                if ("wal".equalsIgnoreCase(journalMode)) {
                    try (Statement st = con.createStatement();
                         ResultSet rs = st.executeQuery("PRAGMA wal_checkpoint(TRUNCATE);")) {
                        if (rs.next() && rs.getInt(1) != 0) {
                            throw new DatabaseBusyException(
                                    "SQLite WAL 仍被其他连接占用（可能存在活动读/写事务），拒绝重置: " + dbFile);
                        }
                    }
                }
                try (Statement st = con.createStatement()) {
                    st.execute("BEGIN EXCLUSIVE;");
                    try {
                        st.execute("ROLLBACK;");
                    } catch (SQLException ignored) {
                        // 回滚失败不影响拒绝/继续流程，连接关闭时 SQLite 会结束事务
                    }
                }
            }
        } catch (DatabaseBusyException e) {
            throw e;
        } catch (SQLException e) {
            throw new DatabaseBusyException(
                    "无法确认 SQLite 数据库处于安全状态，拒绝重置: " + e.getMessage(), e);
        } catch (ClassNotFoundException e) {
            throw new IOException("未找到 SQLite JDBC 驱动 org.sqlite.JDBC", e);
        }
    }

    private static Path resolveDatabaseFile(Path instance, Map<String, String> cfg) throws IOException {
        String dbValue = cfg.getOrDefault("DB", "").trim();
        if (dbValue.isBlank()) {
            throw new IOException("bs.cfg 未配置 DB，拒绝操作");
        }
        Path dbFile = instance.resolve(dbValue).normalize();
        if (!dbFile.startsWith(instance)) {
            throw new UnsafeInstanceException("数据库路径越出实例目录: " + dbValue);
        }
        Path realInstance = instance.toRealPath();
        if (Files.exists(dbFile)) {
            Path realDb = dbFile.toRealPath();
            if (!realDb.startsWith(realInstance)) {
                throw new UnsafeInstanceException("数据库路径经符号链接越出实例目录: " + dbValue);
            }
            return realDb;
        }
        return dbFile;
    }

    private static Path requireTemplate(Path templateDir) throws IOException {
        Path template = templateDir.toAbsolutePath().normalize();
        if (!Files.isDirectory(template)) {
            throw new IOException("模板目录不存在: " + template);
        }
        return template;
    }

    private static Path requireWritableInstance(Path instanceDir) throws IOException {
        Path instance = instanceDir.toAbsolutePath().normalize();
        if (!Files.isDirectory(instance)) {
            throw new IOException("实例不存在，无法重置: " + instance + "。首次创建请使用 init。");
        }
        if (Files.isSymbolicLink(instance)) {
            throw new UnsafeInstanceException("拒绝重置符号链接实例目录: " + instance);
        }
        if (!isDaemonInstance(instance)) {
            throw new UnsafeInstanceException("拒绝重置: " + instance + " 缺少 " + MARKER_FILE
                    + " 标记，不是 DaemonERP 开发实例。");
        }
        return instance;
    }

    private static void ensureResetPaths(Path template, Path instance, Path backups) throws IOException {
        Path realTemplate = canonicalPath(template);
        Path realInstance = canonicalPath(instance);
        Path realBackups = canonicalPath(backups);
        Path lockDir = canonicalPath(lockRoot(instance));
        ensureSeparated(realTemplate, realInstance, "模板目录", "实例目录");
        ensureSeparated(realInstance, realBackups, "实例目录", "备份目录");
        ensureSeparated(realInstance, lockDir, "实例目录", "锁目录");
        ensureSeparated(realBackups, lockDir, "备份目录", "锁目录");
    }

    private static void ensureNotOverlapping(Path first, Path second, String firstLabel, String secondLabel)
            throws IOException {
        ensureSeparated(canonicalPath(first), canonicalPath(second), firstLabel, secondLabel);
    }

    /**
     * 将路径规范化为真实路径；路径尚不存在时，对最近的存在祖先取真实路径后拼接剩余部分，
     * 避免 macOS /var 与 /private/var 之类的符号链接导致前缀比较失效。
     */
    private static Path canonicalPath(Path path) throws IOException {
        Path normalized = path.toAbsolutePath().normalize();
        List<Path> suffix = new ArrayList<>();
        Path existing = normalized;
        while (existing != null && !Files.exists(existing)) {
            suffix.add(0, existing.getFileName());
            existing = existing.getParent();
        }
        if (existing == null) {
            return normalized;
        }
        Path real = existing.toRealPath();
        for (Path name : suffix) {
            real = real.resolve(name);
        }
        return real;
    }

    private static void ensureSeparated(Path first, Path second, String firstLabel, String secondLabel)
            throws UnsafeInstanceException {
        if (first.equals(second) || first.startsWith(second) || second.startsWith(first)) {
            throw new UnsafeInstanceException(firstLabel + "与" + secondLabel + "不能相同或互相包含: "
                    + first + " / " + second);
        }
    }

    private static void rejectSymlinks(Path root) throws IOException {
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                if (Files.isSymbolicLink(dir)) {
                    throw new UnsafeInstanceException("实例目录包含符号链接，拒绝操作: " + dir);
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (Files.isSymbolicLink(file)) {
                    throw new UnsafeInstanceException("实例目录包含符号链接，拒绝操作: " + file);
                }
                return FileVisitResult.CONTINUE;
            }
        });
    }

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

    private static void writeMarker(Path instance, Path template, String language, String instanceId)
            throws IOException {
        String content = "version=1\n"
                + "id=" + instanceId + "\n"
                + "created=" + LocalDateTime.now() + "\n"
                + "language=" + language + "\n"
                + "template=" + template + "\n";
        Files.writeString(instance.resolve(MARKER_FILE), content, StandardCharsets.UTF_8);
    }

    private static String readMarkerId(Path instance) {
        String id = readMarker(instance).getProperty("id");
        return (id == null || id.isBlank()) ? null : id.trim();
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

    private static String instanceToken(Path instance) {
        String id = readMarkerId(instance);
        if (id != null) {
            return "id-" + id;
        }
        return "path-" + sha256Hex(instance.toString());
    }

    private static Path lockRoot(Path instance) {
        String prop = System.getProperty(LOCK_DIR_PROPERTY);
        if (prop != null && !prop.isBlank()) {
            return Paths.get(prop).toAbsolutePath().normalize();
        }
        String root = System.getProperty("daemon.erp.root");
        if (root == null || root.isBlank()) {
            root = System.getenv("DAEMON_ERP_ROOT");
        }
        if (root != null && !root.isBlank()) {
            return Paths.get(root).toAbsolutePath().normalize().resolve("dev").resolve("locks");
        }
        Path parent = instance.getParent();
        return (parent == null ? instance : parent).resolve(".daemon-erp-locks");
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("无法计算实例路径摘要", e);
        }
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

    private static void validateMysqlConfig(Map<String, String> cfg, List<String> problems) {
        String ip = cfg.getOrDefault("IP", "").trim();
        if (ip.isBlank()) {
            problems.add("MySQL 配置缺少 IP");
        }
        String db = cfg.getOrDefault("DB", "").trim();
        if (db.isBlank()) {
            problems.add("MySQL 配置缺少数据库名 DB");
        }
        String driver = cfg.getOrDefault("DRIVER", "").trim();
        if (!driver.toLowerCase(Locale.ROOT).contains("mysql")) {
            problems.add("MySQL 配置的 DRIVER 不是 MySQL 驱动: " + driver);
        }
        String port = cfg.getOrDefault("PORT", "").trim();
        try {
            int value = Integer.parseInt(port);
            if (value < 1 || value > 65535) {
                problems.add("MySQL 端口超出范围: " + port);
            }
        } catch (NumberFormatException e) {
            problems.add("MySQL 端口不是有效数字: " + port);
        }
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

    private static void deleteRecursivelyQuietly(Path root) {
        try {
            deleteRecursively(root);
        } catch (IOException e) {
            System.err.println("[警告] 临时目录清理失败: " + root + "（" + e.getMessage() + "）");
        }
    }

    private static void moveAtomically(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, target);
        }
    }

    private static boolean isSqliteSidecar(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith("-wal") || name.endsWith("-shm") || name.endsWith("-journal");
    }

    private static boolean isSqliteDatabase(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (!(name.endsWith(".db") || name.endsWith(".sqlite") || name.endsWith(".sqlite3"))) {
            return false;
        }
        try (var in = Files.newInputStream(file)) {
            byte[] header = new byte[16];
            int read = in.read(header);
            return read == 16 && "SQLite format 3\u0000".equals(new String(header, StandardCharsets.US_ASCII));
        } catch (IOException e) {
            return false;
        }
    }

    private static Connection openReadOnly(Path dbFile) throws SQLException {
        SQLiteConfig config = new SQLiteConfig();
        config.setReadOnly(true);
        Connection con = DriverManager.getConnection(sqliteUrl(dbFile), config.toProperties());
        try (Statement st = con.createStatement()) {
            st.execute("PRAGMA busy_timeout=1000;");
        } catch (SQLException e) {
            con.close();
            throw e;
        }
        return con;
    }

    private static void requireIntegrity(Path dbFile) throws IOException {
        try (Connection con = openReadOnly(dbFile)) {
            String result = integrityCheck(con);
            if (!"ok".equalsIgnoreCase(result)) {
                throw new IOException("SQLite 完整性检查失败: " + dbFile + " -> " + result);
            }
        } catch (SQLException e) {
            throw new IOException("SQLite 完整性检查失败: " + dbFile + ": " + e.getMessage(), e);
        }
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

    private static ValidationResult invalidResult(Path instance, Path dbFile, String dbType, String language,
                                                  boolean configOk, List<String> missingTables,
                                                  List<String> problems, List<String> notes) {
        return new ValidationResult(instance, dbFile, dbType, language, configOk, false, false,
                0, 0, 0, 0, 0, 0, 0, 0, "", missingTables, problems, notes);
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
            return "mysql".equalsIgnoreCase(databaseType);
        }
    }

    /**
     * 实例互斥锁。held() 为 false 表示锁已被运行中的实例或其他操作占用。
     */
    public static final class InstanceLock implements AutoCloseable {
        private final FileChannel channel;
        private final FileLock lock;
        private final Path lockFile;

        private InstanceLock(FileChannel channel, FileLock lock, Path lockFile) {
            this.channel = channel;
            this.lock = lock;
            this.lockFile = lockFile;
        }

        public boolean held() {
            return lock != null;
        }

        public Path lockFile() {
            return lockFile;
        }

        @Override
        public void close() {
            try {
                if (lock != null) {
                    lock.release();
                }
            } catch (IOException ignored) {
                // 进程退出时操作系统会释放文件锁
            }
            if (channel != null) {
                try {
                    channel.close();
                } catch (IOException ignored) {
                    // 同上
                }
            }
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

    public static class InstanceBusyException extends IOException {
        public InstanceBusyException(String message) {
            super(message);
        }
    }

    public static class DatabaseBusyException extends InstanceBusyException {
        public DatabaseBusyException(String message) {
            super(message);
        }

        public DatabaseBusyException(String message, Throwable cause) {
            super(message);
            initCause(cause);
        }
    }
}
