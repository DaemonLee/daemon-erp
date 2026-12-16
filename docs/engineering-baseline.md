# DaemonERP 工程基线与运行环境说明

本文件对应“工程基线标准化与运行环境治理”阶段，记录实际完成的构建、初始化、启动、测试、兼容性修正与验证边界。所有命令均与当前工程配置一致。

## 一、目标环境

| 项目 | 当前基线 |
| --- | --- |
| JDK | OpenJDK 21（本机验证 21.0.10） |
| Maven | 3.9+（本机验证 3.9.14） |
| 主要构建入口 | `pom.xml` |
| 原生兼容构建 | 根目录 `build.xml`（Ant）、`nbproject/`（NetBeans） |
| 桌面程序入口 | `com.daemon.erp.dev.DaemonErpLauncher` → `bsmf.MainFrame` |
| 数据库 | 默认 SQLite；保留 MySQL 支持 |
| 已验证平台 | macOS aarch64 |
| 未执行平台 | Windows、Linux、MySQL 实库、完整 Swing 人工业务流程 |

## 二、构建体系

### 2.1 Maven 源码与资源布局

- `sourceDirectory`：`src`（保留原工程非标准目录）。
- `testSourceDirectory`：`tests`。
- `src/resources` 复制到 classpath 的 `resources/`。
- `src/images` 复制到 classpath 的 `images/` 与 `target/images/`。
- `sf/data`、`sf/jasper`、`sf/zebra`、`sf/edi`、`sf/conf`、`sf/logs`、`sf/temp`、`sf/attachments` 在 `prepare-package` 阶段复制到 `target/`，形成可独立运行的发行目录。
- `lib/bsmf.jar` 通过 system scope 参与编译，并显式复制到 `target/lib/`。
- 其余运行依赖由 `maven-dependency-plugin` 复制到 `target/lib/`。

### 2.2 关键依赖调整

- `maven.compiler.release=21`。
- Jetty 统一为 `9.4.31.v20200723`，与源码中的 `javax.servlet` 和本地 `lib` 一致。
- JasperReports 统一为 `6.20.6`，与 `lib/jasperreports-6.20.6.jar` 一致。
- `javax.servlet-api` 改为 compile scope，确保嵌入式 Jetty 运行时依赖进入 `target/lib`。
- 移除未被源码/字节码引用的 SWT 依赖和平台 profiles，消除 `${swt.*}` 依赖解析错误与平台差异。
- JUnit 4 保留 compile scope（`src/utilities/bsTest*.java` 属于主源码）；JUnit 5 为 test scope。

### 2.3 标准命令

```bash
mvn clean compile
mvn test
mvn clean package
```

构建产物：

```text
target/
├── daemon-erp.jar
├── lib/                  # 运行依赖 + bsmf.jar
├── data/                 # SQLite 模板数据
├── images/ jasper/ edi/ zebra/ conf/ logs/ temp/ attachments/
└── bs.cfg                # 从 scripts/bs.cfg 复制的运行配置
```

`target/daemon-erp.jar` 的 Manifest 包含：

- `Main-Class: com.daemon.erp.dev.DaemonErpLauncher`
- `Implementation-Title: DaemonERP`
- `Implementation-Version: 1.0.0-SNAPSHOT`
- `Class-Path: lib/...`（Maven 运行依赖；`bsmf.jar` 由启动脚本通过 `-cp "target/lib/*"` 提供）

> `java -jar target/daemon-erp.jar` 不是推荐入口，因为 system scope 的 `bsmf.jar` 不会自动写入 Manifest 的 Class-Path。推荐使用 `scripts/dev/start.sh`，或在 `target` 目录执行：
>
> ```bash
> java -cp "daemon-erp.jar:lib/*" com.daemon.erp.dev.DaemonErpLauncher
> ```

### 2.4 Ant 与 NetBeans

- 根目录 `build.xml` 保留，作为原生 Ant 兼容构建；`JDK` 属性需由使用者设置为本机 JDK 路径，例如 `ant -DJDK="$(/usr/libexec/java_home -v 21)" main`。
- Ant 产物 `test/dist/daemon-erp.jar` 的 `Main-Class` 为 `com.daemon.erp.dev.DaemonErpLauncher`；jar 本身不包含第三方依赖，`lib` 下的 jar 会被复制到 `test/dist`。
- 支持的启动方式（工作目录必须是开发实例目录）：

  ```bash
  cd dev/instance
  java -cp "<project>/test/dist/daemon-erp.jar:<project>/test/dist/*" \
       com.daemon.erp.dev.DaemonErpLauncher
  ```

  `java -jar test/dist/daemon-erp.jar` 无法加载外部依赖，不作为受支持入口。
- `nbproject/project.properties` 保留 NetBeans 工程；已修正 JasperReports 引用为实际存在的 `lib/jasperreports-6.20.6.jar`。
- `scripts/build.xml` 为历史发行脚本，已标记为兼容参考，并将构建机绝对路径改为 `${java.home}` 与工程相对目录。

## 三、统一启动入口

`DaemonErpLauncher` 在调用 `bsmf.MainFrame.main` 之前输出并写入 `logs/daemon-erp-startup.log` 的诊断信息：

- DaemonERP 工程版本；
- Java 版本、厂商、Java 目录；
- 操作系统与架构；
- JVM 工作目录与实例目录；
- `bs.cfg` 位置；
- 数据库类型、驱动、用户（不输出口令）、语言/国家；
- SQLite 数据库绝对路径与文件状态；
- 依赖目录 `data/images/jasper/edi/conf/logs/temp` 是否存在；
- `bsmf.MainFrame` 是否在 classpath 中。

`bsmf.MainFrame` 使用相对路径读取 `bs.cfg`、`data`、`images`、`jasper`、`edi`、`conf`、`logs`、`temp`，因此启动脚本必须先 `cd` 到开发实例目录。

`--diagnose` 仅输出诊断信息，不启动 Swing：

```bash
scripts/dev/start.sh --diagnose
```

## 四、安全开发实例

### 4.1 目录约定

```text
dev/
├── instance/             # 长期开发实例（.gitignore 忽略）
├── backups/              # reset 生成的备份（.gitignore 忽略）
└── locks/                # 实例运行锁（.gitignore 忽略）
```

实例目录包含：

- `bs.cfg`：SQLite 配置，`DB=data/<lang>/bsdb.db`；
- `data/`：从 `sf/data` 复制的完整模板，含各语言数据库与 CSV；
- `images/ jasper/ zebra/ edi/ conf/ logs/ temp/ attachments/ custom/ patches/`；
- `bslogging.properties`、`.patch`；
- `.daemon-erp-instance`：实例标记文件，reset 安全校验依据。

### 4.2 命令

```bash
scripts/dev/build.sh                 # mvn clean package
scripts/dev/init.sh                  # 首次初始化，默认 en
scripts/dev/init.sh --lang zh        # 选择中文模板
scripts/dev/start.sh                 # 启动 Swing
scripts/dev/verify.sh                # SQLite 完整性 + 基础数据校验
scripts/dev/reset.sh                 # 交互确认后备份并重建
scripts/dev/reset.sh --yes           # 非交互确认
scripts/dev/reset.sh --yes --lang en # 重置并显式切换语言
```

`reset` 未指定 `--lang` 时保留原实例语言；显式指定时才切换。

Windows 对应 `scripts/dev/*.bat`，路径均使用引号处理空格。

### 4.3 安全规则

- `init` 在实例目录已存在、已有 `bsdb.db` 或无 `.daemon-erp-instance` 标记时拒绝覆盖。
- 启动、初始化、备份、重置共用实例锁（`dev/locks/<instance-id>.lock`）；正常运行中的实例执行 reset 会以退出码 4 被拒绝。
- `reset` 必须显式确认；先检查 SQLite 活动事务/独占访问，再用 `VACUUM INTO` 生成一致性备份。
- 备份会校验 SQLite 完整性、配置与必要运行资源；备份失败时立即终止重置。
- 新实例在实例同级的临时目录初始化并校验，再通过目录移动原子替换；替换失败时恢复原实例。
- `reset` 只允许操作带标记文件的实例，并拒绝模板、实例、备份目录互相重叠及符号链接路径。
- 正常启动、编译和测试不执行任何删除或重置数据库的动作。
- 测试只使用 JUnit `@TempDir` 数据库副本，不写入 `sf/` 与 `dev/instance`。
- `verify` 校验数据库类型（sqlite/mysql）与配置；SQLite 执行真实连接和 `PRAGMA integrity_check`，检查 `user_mstr`、`menu_mstr`、`menu_tree`、`perm_mstr`、`site_mstr`、`item_mstr`、`ov_ctrl`；MySQL 仅做配置检查，输出明确标注“连接未验证”。

### 4.4 首次登录提示

模板数据库的 `ov_mstr.ov_currency` 为空，原生程序在首次成功登录后可能弹出国家/币种选择框。选择目标国家即可；程序会以追加方式写入 `bs.cfg` 的 `COUNTRY=` 行，这是原生日志行为，`MainFrame` 以最后一行为准。请避免在未选择的情况下直接回车。

## 五、自动化测试

执行：

```bash
mvn test
```

测试类位于 `tests/com/daemon/erp/baseline/`：

| 测试类 | 覆盖内容 |
| --- | --- |
| `ProjectBaselineTest` | 国际化资源、SQLite 驱动、配置模板、模板库基础数据、NetBeans Jasper 引用 |
| `NativeBusinessCompatTest` | `admData.getUserMstr/getSiteMstr/getOVCtrl`、`invData.getWareHouseMstr/getWorkCenterMstr/getItemMstr`、`engData.getECNMstr`、`getLoginInit` 菜单与权限 |
| `DevInstanceManagerTest` | 初始化、重复初始化拒绝、重置确认、备份、语言选择、实例隔离、基础数据计数 |
| `DatabaseSafetyTest` | 事务提交/回滚、完整性检查、启动诊断只读性、口令不落日志、非法语言 |
| `SecurityBaselineTest` | `.gitignore`、示例配置、私钥/令牌特征、构建文件私人路径、自动更新目标边界 |
| `JasperReportConsistencyTest` | 91 份已编译报表可加载、无私人路径、源模板例外说明 |
| `DevInstanceSafetyTest` | 运行锁互斥、活动 SQLite 写事务拒绝重置、并发锁、一致性备份、模板损坏回滚、语言保留、路径重叠/符号链接拒绝 |
| `DevInstanceVerifyTest` | SQLite 合法/缺失/损坏配置、未知与空白 DBTYPE、MySQL 配置校验与连接未验证说明 |
| `DevInstanceCliTest` | 真实 CLI 初始化默认英文、中文重置保留语言、显式切换英文、非法语言拒绝、verify 非零退出码 |
| `DevInstanceInstallTest` | 实例替换失败回滚、替换成功后旧目录清理 |
| `MainFrameStateTest` | MainFrame 静态状态保存/恢复与临时数据源关闭 |

测试使用真实 SQLite JDBC 与真实原生 Java 业务方法，不使用无条件通过或仅检查文件存在的断言。

## 六、兼容性修正记录

| 问题 | 处理 |
| --- | --- |
| `About.java` 与 `About.form` 品牌内容不一致 | 两者统一为 DaemonERP 文案，并增加上游兼容版本说明 |
| DaemonERP 版本与 BlueSeer 兼容版本混淆 | `pom.xml`/Manifest 使用 `1.0.0-SNAPSHOT`；数据库 `ov_ctrl.ov_version=7.0` 明确标注为上游兼容版本 |
| EDI cXML 凭证 domain 被误改 | 回退为协议示例值 `BlueSeerCo` |
| 证书别名被不必要修改 | `InstallCert.java` 回退为 `blueseer-` 前缀 |
| Jasper 源模板与编译报表含私人路径 | 4 个 `.jrxml` 的 `SUBREPORT_DIR` 改为 `"./"`，重新编译其中 3 个可编译报表 |
| 自动更新指向上游制品 | 不放置 `dist/blueseer.jar`；`JARDIR` 不配置；文档禁止调用上游自动更新，避免覆盖 `daemon-erp.jar` |
| 历史发行脚本含构建机绝对路径 | `bslinuxzip.sh`、`debprep.sh`、`scripts/build.xml` 参数化；`pack*.bat`、`*.iss` 标记为历史参考 |
| `.gitignore` 错误忽略 `test/` 目录 | 改为按 `test/data/`、`test/dist/` 等运行子目录忽略；新增 `dev/`；`tests/` 保持可提交 |
| NetBeans 引用不存在的 Jasper 版本 | 修正为 `jasperreports-6.20.6.jar` |
| Maven 解析 `${swt.*}` 失败 | 移除未使用的 SWT 依赖与 profiles |

## 七、安全治理

### 7.1 工作区扫描

- 未发现私钥、AWS Access Key、GitHub Token、OpenAI Key、Slack Token。
- `sf/conf/web.properties` 为 HTTPS 示例配置，`some/path/somecert.p12`、`somestorepass`、`somekeypass` 为占位值。
- `scripts/bs.cfg*` 中的 `bs_user/bspasswd` 为公开演示默认值，不是生产凭据。
- `api_mstr`/`apid_meta` 示例数据中的密钥字段已为空；`api_user='api_key'` 是字段名占位，不是凭据。
- 已移除源码与报表中的 `/home/vaughnte` 私人路径；历史构建路径已参数化或标记。

### 7.2 Git 历史扫描

只读执行了针对私钥、AWS Key、GitHub Token 的 `git log -G` 扫描，未发现命中。

历史提交中可能存在上游构建机路径（如 `/home/vcs`），属于历史构建配置，不是凭据。本阶段未重写 Git 历史、未删除历史提交、未修改远程仓库、未轮换任何外部凭据。

如后续确认历史提交中存在真实凭据，应人工评估后通过凭据轮换与受控历史清理处理。

## 八、日志与故障诊断

- 启动诊断输出到标准输出，并追加到 `<instance>/logs/daemon-erp-startup.log`。
- `bsmf.MainFrame` 原有的 `util.logging` 与 `data/sys.log` 能力保留。
- `bslogging.properties` 从 `sf/` 复制到实例目录，启动参数显式指定。
- 登录失败时不输出明文密码；启动诊断不解析或打印 `PASS`。
- 常见问题：
  - `Error: Cannot read bs.cfg`：未从实例目录启动，使用 `scripts/dev/start.sh`。
  - `数据库文件不存在`：执行 `scripts/dev/init.sh`。
  - `SQLite 连接失败`：执行 `scripts/dev/verify.sh` 查看完整性检查结果。
  - 缺少 `bsmf.MainFrame`：确认使用 `target/lib/*` 或 `scripts/dev/start.sh` 的 classpath。

## 九、当前验证范围

已实际执行：

1. JDK 21.0.10 环境检查。
2. `mvn clean compile`（367 个源文件）。
3. `mvn test`（32 个测试全部通过）。
4. `mvn clean package`（生成 `target/daemon-erp.jar`、`target/lib` 与运行资源）。
5. `scripts/dev/init.sh`（英文模板，SQLite 完整性 ok）。
6. 重复 `init` 拒绝覆盖，已有标记数据保持。
7. `scripts/dev/reset.sh` 无确认拒绝；`--yes` 生成备份并重建。
8. 原生 Swing 启动（登录窗口可见，标题 `DaemonERP`）。
9. 调用原生 `MainFrame.doLogin()`，`admin/admin` 返回成功，`userid=admin`，加载 337 条菜单、377 条权限，数据库兼容版本 7.0。
10. 停止程序后数据库 SHA-256 不变，业务标记数据仍在。
11. `scripts/dev/verify.sh` 通过。
12. Git 工作区差异检查（未提交、未推送）。

未验证：

- Windows、Linux 实机启动；
- MySQL 实库连接与查询；
- 完整人工业务流程（订单、库存交易、EDI 传输、打印）；
- 全部 Jasper 报表的实际渲染（已验证 91 份可加载）；
- 历史 Windows 安装器、Debian 打包与上游自动更新流程。

## 十、下一阶段 Spring Boot 服务化准备

1. 以现有 `com.blueseer.*Data` 数据访问方法为边界，梳理服务接口与事务边界。
2. 将 `bsmf.MainFrame` 的静态配置与连接管理抽取为可注入的配置/数据源组件。
3. 先建立只读查询服务（用户、组织、物料、库存、工程变更），再逐步覆盖写操作。
4. 保留现有 SQLite/MySQL 表结构，通过兼容层而非重写业务 SQL。
5. 将 `tests/` 中的原生业务兼容测试作为服务化回归基线。
