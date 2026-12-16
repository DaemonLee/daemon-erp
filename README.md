# DaemonERP

**Daemon Enterprise Resource Planning（Daemon智能制造管理平台）**

DaemonERP 是面向制造业的企业资源计划与生产管理平台基线项目。当前版本基于开源 ERP 项目 BlueSeer 的源代码与数据模型建立，第一阶段目标是形成品牌独立、来源清晰、原生业务兼容、可持续开发的工程基线。

- 项目名称：DaemonERP
- 中文名称：Daemon智能制造管理平台
- 项目仓库名：daemon-erp
- 当前版本：1.0.0-SNAPSHOT
- Maven 坐标：`com.daemon.erp:daemon-erp:1.0.0-SNAPSHOT`
- 新增 Java 代码包名前缀：`com.daemon.erp`
- 许可证：MIT License

> 说明：本阶段仅完成项目初始化、品牌调整和基础工程整理。ERP、MES、WMS、APS、QMS、SCM 及 AI 能力中的新增规划尚未实现，文中已明确区分“当前能力”与“后续规划”。

## 一、项目定位

DaemonERP 面向离散制造与流程制造企业，围绕财务、供应链、生产执行、库存、质量和企业协同等核心业务，逐步建设统一的企业资源计划与智能制造管理平台。

当前阶段保留上游成熟的桌面端 ERP 业务能力与数据模型，后续再分阶段开展架构现代化、Web 化、多组织多工厂、业务扩展与 AI 智能化建设。

## 二、当前已具备的功能模块

以下模块来自当前源码实际结构（`src/com/blueseer` 与 `src/utilities`），本阶段未新增或重写业务功能：

| 领域 | 源码包 | 当前能力概览 |
| --- | --- | --- |
| 财务与会计 | `fgl` | 总账、会计科目、银行与现金、税务、预算/余额、工资、财务报表 |
| 应收账款 | `far` | 应收交易、收款、账龄、发票 |
| 应付账款 | `fap` | 应付凭证、付款、账龄、1099 打印 |
| 库存与成本 | `inv` | 物料主数据、仓库/库位、库存交易、BOM、工艺路线、成本滚算、批次/序列 |
| 采购 | `pur` | 采购订单、请购、供应商价格、采购报表 |
| 订单管理 | `ord` | 销售订单、报价、订单变更、服务订单、订单排程 |
| 生产管理 | `prd` | 工单、报工、工序扫描、计划生产、报废、返工、OEE |
| 工程管理 | `eng` | 工程变更（ECN）、任务、研发/版本数据 |
| 计划与排程 | `sch` | 预测、MRP、组件需求、计划投影、排程 |
| 发货与收货 | `shp` / `rcv` | 装箱、发货确认、拣货、收货 |
| 运费管理 | `frt` | 承运商、运费代码、司机/车辆、运费发票 |
| 客户与供应商 | `ctr` / `vdr` | 客户、供应商、销售代表、价格与交叉引用 |
| 人力资源 | `hrm` | 员工、班次、培训 |
| 考勤 | `tca` | 打卡、考勤审批、考勤报表 |
| 标签打印 | `lbl` | 标签、托盘标签、地址标签、自定义扫描 |
| EDI 与集成 | `edi` / `EDIMaps` | X12、EDIFACT、CSV、Flat File、XML、JSON 映射，AS2/FTP 通信，工作流 |
| 服务端接口 | `srv` / `utilities` | HTTP/Servlet 数据服务、API Server、后台通信服务 |
| 定时任务 | `crn` | 系统任务、FTP、AS2、工作流等后台调度 |
| 系统管理 | `adm` | 用户与权限、菜单、面板、系统参数、打印、语言资源 |

此外还包括 JasperReports 报表、Zebra/UCC 标签、SQLite/MySQL 数据库访问等基础能力。

## 三、当前技术架构

- **客户端**：Java Swing 桌面应用，菜单驱动；业务界面为独立 JPanel。
- **模块加载**：面板类名存储在数据库菜单/面板配置中，运行时通过反射加载，菜单与用户权限关联。
- **桌面框架**：上游 `bsmf.jar` 提供 `bsmf.MainFrame` 主框架、登录、菜单和基础服务。
- **服务端**：内置 Jetty/Servlet 服务与 API Server，可用于系统间集成。
- **调度**：Quartz 与自定义后台任务/通信进程。
- **数据库**：单机默认 SQLite；多客户端部署可使用 MySQL。
- **国际化**：`src/resources/bs*.properties` 资源包，支持英语、中文、法语、西班牙语、德语、罗马尼亚语、土耳其语、阿拉伯语等。
- **报表与打印**：JasperReports、PDF、Zebra 标签。
- **构建**：Maven、Apache Ant、NetBeans 三种方式并存。

## 四、源码目录说明

```text
.
├── src/
│   ├── com/blueseer/          # 现有业务模块（本阶段保留原包结构）
│   ├── EDIMaps/               # EDI 映射与转换程序
│   ├── utilities/             # 服务端、后台任务、工具程序
│   ├── images/                # 客户端图片与品牌资源
│   └── resources/             # 国际化资源
├── lib/                       # 本地依赖与 bsmf.jar 桌面框架
├── sf/                        # 运行期数据、配置、报表、标签、EDI、图片等资源
├── scripts/                   # 安装、打包、补丁、服务、配置脚本
├── scripts/dev/               # 本阶段新增：构建/初始化/启动/重置/验证脚本
├── tests/                     # JUnit 5 自动化测试（可提交）
├── daemon-erp-server/         # 独立 Spring Boot 后端工程（阶段 2.1）
├── dev/                       # 本地开发实例与备份（.gitignore 忽略）
├── test/                      # 原生测试实例脚本与运行目录
├── nbproject/                 # NetBeans 工程配置
├── build.xml                  # Ant 构建脚本
├── pom.xml                    # Maven 构建脚本
├── LICENSE                    # MIT 许可证
├── TRADEMARK_POLICY.md        # 上游商标政策原文
├── docs/brand-compatibility.md    # 品牌与技术标识兼容性登记
├── docs/engineering-baseline.md   # 工程基线、构建、实例、测试与验证边界
├── docs/spring-boot-backend.md    # Spring Boot 后端工程说明
└── docs/api-conventions.md        # API 统一响应、错误码、校验与异常约定
```

## 五、开发环境与运行要求

- **JDK**：本阶段目标开发与运行环境为 **JDK 21**（本机验证 OpenJDK 21.0.10）。
- **Maven**：主要构建工具，要求 Maven 3.9+（本机验证 3.9.14）。
- **图形界面**：Swing 桌面应用，需要可用图形会话；无图形环境可使用 `--diagnose` 做启动诊断。
- **数据库**：默认 SQLite，无需独立数据库服务；MySQL 模式保留，需要 MySQL 服务。
- **平台**：本阶段在 macOS aarch64 完成实际构建、测试与启动验证；Windows、Linux 未实机验证。
- **原生兼容**：Apache Ant 与 NetBeans 工程配置保留，不作为本阶段主构建入口。

## 六、构建与启动

### 6.1 Maven 标准命令

```bash
mvn clean compile
mvn test
mvn clean package
```

主要产物：

```text
target/
├── daemon-erp.jar
├── lib/                       # 运行依赖 + bsmf.jar
├── data/ images/ jasper/ edi/ zebra/ conf/ logs/ temp/ attachments/
└── bs.cfg
```

`daemon-erp.jar` 的 Manifest 主类为 `com.daemon.erp.dev.DaemonErpLauncher`，它完成启动诊断后委托 `bsmf.MainFrame`。由于 `bsmf.jar` 以 system scope 参与编译，推荐使用 `scripts/dev/start.sh` 启动，或在 `target` 目录执行：

```bash
java -cp "daemon-erp.jar:lib/*" com.daemon.erp.dev.DaemonErpLauncher
```

> `java -jar target/daemon-erp.jar` 不会自动包含 system scope 的 `bsmf.jar`，不作为推荐入口。

### 6.2 统一开发脚本

```bash
scripts/dev/build.sh                 # 构建
scripts/dev/init.sh                  # 首次创建开发实例（默认 en）
scripts/dev/init.sh --lang zh        # 使用中文模板
scripts/dev/start.sh                 # 启动原生 Swing
scripts/dev/start.sh --diagnose      # 只输出启动诊断
scripts/dev/verify.sh                # 校验实例
scripts/dev/reset.sh                 # 确认后备份并重置
scripts/dev/reset.sh --yes           # 非交互确认
scripts/dev/reset.sh --yes --lang en # 重置并显式切换语言
```

`reset` 未指定 `--lang` 时保留原实例语言；显式指定时才切换。重置必须取得实例运行锁并通过 SQLite 安全状态检查，运行中的实例会被拒绝（退出码 4）。

Windows 使用同目录的 `build.bat`、`init.bat`、`start.bat`、`reset.bat`、`verify.bat`。

### 6.3 Ant 兼容构建

1. 指定本机 JDK：`ant -DJDK="$(/usr/libexec/java_home -v 21)" main`。
2. 产物为 `test/dist/daemon-erp.jar`，Manifest 的 `Main-Class` 为 `com.daemon.erp.dev.DaemonErpLauncher`。
3. Ant 产物不包含第三方依赖，需在实例目录中使用外部 classpath 启动：

   ```bash
   cd dev/instance
   java -cp "<project>/test/dist/daemon-erp.jar:<project>/test/dist/*" \
        com.daemon.erp.dev.DaemonErpLauncher
   ```

   `java -jar test/dist/daemon-erp.jar` 缺少外部依赖，不是受支持的启动方式。
4. 旧 `test/refresh_*.sh|bat` 仅作为历史测试实例脚本保留；推荐使用 `scripts/dev/` 的安全实例流程。

### 6.4 NetBeans

使用 NetBeans 打开项目根目录即可；运行工作目录应设置为开发实例目录（默认 `dev/instance`），而不是工程根目录。

### 6.5 原生兼容层（阶段 2.2）

daemon-erp-server 通过最小同进程适配层调用原生 `admData.getSiteMstr`，不复制原生源码、不引入完整 `lib/`、不新增业务 REST 接口。

```bash
scripts/dev/install-legacy-artifacts.sh          # 构建并安装原生 jar 与 bsmf.jar
mvn -f daemon-erp-server/pom.xml clean test      # 服务端测试
mvn -f daemon-erp-server/pom.xml clean package   # 服务端构建
```

兼容层位于 `com.daemon.erp.legacy`（port/adapter/context/model）。默认启动不初始化原生上下文；详细依赖、并发限制和验证结果见 [docs/legacy-compatibility-layer.md](docs/legacy-compatibility-layer.md)。

### 6.6 ERP 数据源（阶段 2.3）

默认不启用数据库访问。启用 SQLite 示例：

```bash
DAEMON_ERP_DATASOURCE_ENABLED=true \
DAEMON_ERP_DATASOURCE_TYPE=sqlite \
DAEMON_ERP_SQLITE_PATH=/path/to/dev/instance/data/en/bsdb.db \
java -jar daemon-erp-server/target/daemon-erp-server-1.0.0-SNAPSHOT.jar
```

MySQL 使用 `DAEMON_ERP_MYSQL_URL`、`DAEMON_ERP_MYSQL_USERNAME`、`DAEMON_ERP_MYSQL_PASSWORD`，并设置 `DAEMON_ERP_DATASOURCE_TYPE=mysql`。

启用后，后端会校验文件/连接与必要表；SQLite 开发实例会被加锁，运行期间 `reset.sh` 会被拒绝。配置错误或连接失败会终止启动，不会回退到其他数据库。完整配置、连接池、生命周期和限制见 [docs/datasource-management.md](docs/datasource-management.md)。

服务端测试包含 SQLite 实测与 MySQL 配置/连接失败验证；当前环境没有可用 MySQL 实例，未执行真实 MySQL 查询。

### 6.7 API 统一响应与异常规范（阶段 2.4）

新增业务 REST 接口统一返回 `ApiResponse`（`code` / `message` / `data`），错误码与 HTTP 状态码分离，参数校验失败返回 `INVALID_ARGUMENT` 400 及 `data.violations`。全局异常由 `@RestControllerAdvice` 统一处理，原生 `LegacyQueryResult` 通过 `LegacyApiResponseMapper` 转换。

`GET /api/system/health` 与 `GET /api/system/info` 保持原有响应结构，不使用统一包装。完整错误码表、校验结构、异常映射、原生状态转换与敏感信息要求见 [docs/api-conventions.md](docs/api-conventions.md)。

## 七、开发数据库初始化

### 7.1 安全开发实例（推荐）

```bash
scripts/dev/init.sh --lang en
scripts/dev/verify.sh
scripts/dev/start.sh
```

初始化行为：

- 从 `sf/data` 模板创建 `dev/instance`；
- 首次初始化不覆盖已有实例或已有数据库；
- 生成 `bs.cfg`，数据库为 `data/<lang>/bsdb.db`；
- 复制 `data/images/jasper/zebra/edi/conf/logs/temp/attachments/custom/patches`；
- 执行 SQLite `PRAGMA integrity_check` 并校验用户、菜单、权限、组织等基础数据；
- 默认管理员为 `admin / admin`，首次登录后请立即修改。

### 7.2 重置与备份

```bash
scripts/dev/reset.sh          # 交互输入 yes
scripts/dev/reset.sh --yes    # 非交互
```

重置前会复制到 `dev/backups/<instance>-<timestamp>`；只允许操作带 `.daemon-erp-instance` 标记的实例，避免误删其他目录。

重置流程：

1. 获取实例运行锁（启动程序、初始化、备份、重置共用；锁文件位于 `dev/locks`，按实例标记中的稳定 id 命名）。
2. 检查 SQLite 是否存在活动事务或无法取得独占访问，数据库不安全时拒绝重置。
3. 使用 `VACUUM INTO` 生成一致性数据库快照，并校验备份数据库完整性、配置与运行资源。
4. 在实例同级的临时目录初始化新实例并完整校验。
5. 通过目录移动原子替换；失败时恢复原实例，原实例在新实例就绪前不会被删除。
6. 未指定 `--lang` 时保留原语言；显式指定时才切换。

### 7.3 MySQL

`scripts/bs_install.sh`、`scripts/bs_install.bat`、`scripts/mysql_install.*` 与 `scripts/mysql_schema.bat` 保留。本阶段未修改 MySQL 表结构，也未执行 MySQL 实库验证。

### 7.4 自动化测试

```bash
mvn test
```

测试位于 `tests/com/daemon/erp/baseline/`，覆盖工程资源、SQLite、原生业务查询、登录初始化数据、实例安全、事务、启动只读性、敏感信息基线与 Jasper 报表一致性。详细说明见 [docs/engineering-baseline.md](docs/engineering-baseline.md)。

### 7.5 日志与常见问题

- 启动诊断写入 `<实例>/logs/daemon-erp-startup.log`，包含 Java 版本、工作目录、配置位置、数据库类型与文件位置。
- `Error: Cannot read bs.cfg`：未从实例目录启动，请使用 `scripts/dev/start.sh`。
- 数据库文件不存在：先执行 `scripts/dev/init.sh`。
- 首次登录弹出国家/币种选择：选择目标国家后提交；模板数据库默认未预置币种。
- 登录失败时程序不会输出明文密码；如需排查，请查看启动日志与 `data/sys.log`。

## 八、Spring Boot 后端工程（阶段 2.1）

新增独立 Maven 工程 `daemon-erp-server/`：

- Java 21、Spring Boot 4.2.0、Maven；
- 默认监听 `127.0.0.1:8080`，原生 Jetty 默认端口为 `8088`，两者不冲突；
- 提供 `GET /api/system/health` 与 `GET /api/system/info`；
- 不连接数据库、Redis 或其他外部服务，不包含认证权限与业务接口；
- 不修改根目录 `pom.xml`、原生 `src/`、Swing、Jetty 或数据库。

```bash
cd daemon-erp-server
mvn clean test
mvn clean package
java -jar target/daemon-erp-server-1.0.0-SNAPSHOT.jar
```

端口可通过 `DAEMON_ERP_SERVER_PORT`、`DAEMON_ERP_SERVER_ADDRESS` 或 `--server.port=...` 覆盖。详细说明见 [docs/spring-boot-backend.md](docs/spring-boot-backend.md)。

## 九、后续发展方向（规划，尚未实现）

- Spring Boot 接入原生 ERP 业务（基础工程已建立，业务迁移未开始）
- Vue 3 前后端分离
- 多组织及多工厂管理
- ERP 核心业务深化
- MES 制造执行管理
- WMS 仓储管理
- APS 高级计划排程
- QMS 质量管理
- SCM 供应链协同
- AI Agent、MCP 及 RAG 能力
- 企业级权限、审计、事务及异常恢复

以上内容为后续演进方向，不代表当前版本已具备相应能力。

## 十、开源许可与上游来源

- 本项目保留上游 MIT License 全文：[LICENSE](LICENSE)。
- 上游项目：BlueSeer ERP
- 上游仓库：<https://github.com/BlueSeerERP/blueseer>
- 上游主分支：`bsmaster`
- 上游来源基线提交：`17a891d1857df02f868f64ae8fc769531beff47a`
- DaemonERP 工程基线提交：`14485e84`（第一阶段初始化提交）
- 上游兼容版本：数据库 `ov_ctrl.ov_version=7.0`；`OVData.major=8.0` 为上游代码常量
- 上游作者与版权：Terry Evans Vaughn
- 上游商标与 Logo 政策：[TRADEMARK_POLICY.md](TRADEMARK_POLICY.md)

DaemonERP 是独立维护的衍生项目，与 BlueSeer LLC 无隶属或背书关系。原始版权、许可证、第三方授权信息及上游署名继续保留；BlueSeer 名称与 Logo 不作为 DaemonERP 的独立品牌使用。

本次改造保留完整 Git 提交历史、作者、时间和标签，不重新初始化仓库，不修改历史提交。品牌与技术标识的保留/迁移清单见 [docs/brand-compatibility.md](docs/brand-compatibility.md)。
