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
├── test/                      # 本地测试实例初始化脚本
├── nbproject/                 # NetBeans 工程配置
├── build.xml                  # Ant 构建脚本
├── pom.xml                    # Maven 构建脚本
├── LICENSE                    # MIT 许可证
├── TRADEMARK_POLICY.md        # 上游商标政策原文
└── docs/brand-compatibility.md# 品牌与技术标识兼容性登记
```

## 五、开发环境与运行要求

- **JDK**：上游工程声明使用 JDK 26 构建；`pom.xml` 当前仍配置 `maven.compiler.release=26`，本阶段未调整第三方依赖和 JDK 要求。
- **本机验证环境**：macOS + OpenJDK 21。使用 JDK 21 对全部源码执行 `--release 21` 编译成功（3673 个 class），说明源码主体兼容 Java 21。
- **图形界面**：Swing 桌面应用，需要可用图形会话。
- **数据库**：默认 SQLite，无需独立数据库服务；MySQL 模式需要 MySQL 服务。
- **构建工具**：Maven 或 Ant 或 NetBeans。当前环境未安装 Ant，Maven 构建受 JDK 26、macOS SWT profile 与部分依赖版本差异影响，详见“构建与启动”。

## 六、构建与启动

### 6.1 Maven

```bash
mvn -U package dependency:copy-dependencies -DoutputDirectory=./target/lib
cd target
java -cp "lib/*" bsmf.MainFrame
```

Maven 产物名称为 `daemon-erp.jar`，依赖被复制到 `target/lib`。如果本机 JDK 低于 26，需要通过命令行覆盖编译版本（例如 `-Dmaven.compiler.release=21`），并确保当前平台存在对应的 SWT profile。

> 当前 `pom.xml` 仍包含上游遗留的 Jetty 12.1.14 依赖坐标，该版本在 Maven Central 不可解析；macOS 也没有预置 SWT profile。本阶段未擅自升级或替换依赖，Maven 依赖治理留待后续阶段。本机已使用 Ant + JDK 21 完成全量编译与 `daemon-erp.jar` 打包验证。

### 6.2 Ant

1. 修改 `build.xml` 中的 `JDK` 属性为本机 JDK 路径。
2. 执行：

```bash
ant main
cd test
./refresh_test_linux.sh      # Linux/macOS
# 或 refresh_test_win.bat    # Windows
cd ..
ant run
```

Ant 产物名称为 `test/dist/daemon-erp.jar`，同时会把 `lib` 下的依赖复制到 `test/dist`。

### 6.3 NetBeans

1. 使用 NetBeans 打开项目根目录。
2. 将运行工作目录设置为 `test`。
3. 执行构建并运行。默认登录账号为 `admin` / `admin`。

### 6.4 本机已验证的开发编译方式

```bash
mkdir -p /tmp/daemon-build
javac -d /tmp/daemon-build --release 21 -encoding UTF-8 -cp "lib/*" $(find src -name '*.java')
cd test
java -Djava.util.logging.config.file=bslogging.properties \
     -cp "/tmp/daemon-build:../src:../lib/*" bsmf.MainFrame
```

## 七、数据库初始化

### 7.1 SQLite 本地测试实例

```bash
cd test
./refresh_test_linux.sh   # Linux/macOS
# 或 refresh_test_win.bat # Windows
```

脚本会复制 `sf/data`、`sf/edi`、`sf/jasper`、`sf/zebra`、`sf/images`、`sf/conf` 等运行资源，并生成 SQLite `bs.cfg`。默认数据库文件为 `data/en/bsdb.db`，默认账号 `admin` / `admin`。

### 7.2 MySQL

使用 `scripts/bs_install.sh`（Linux）或 `scripts/bs_install.bat`（Windows）初始化 MySQL 数据库；也可参考 `scripts/mysql_install.*`、`scripts/mysql_schema.bat`。数据库名、用户、表结构在本阶段保持不变。

> 注意：`sf/data` 中的数据库结构与版本标识属于上游兼容数据，本阶段未修改表名、字段名、业务编码或历史数据。

## 八、后续发展方向（规划，尚未实现）

- Spring Boot 后端服务化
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

## 九、开源许可与上游来源

- 本项目保留上游 MIT License 全文：[LICENSE](LICENSE)。
- 上游项目：BlueSeer ERP
- 上游仓库：<https://github.com/BlueSeerERP/blueseer>
- 上游主分支：`bsmaster`
- 本次改造基线提交：`17a891d1857df02f868f64ae8fc769531beff47a`（上游版本 8.0）
- 上游作者与版权：Terry Evans Vaughn
- 上游商标与 Logo 政策：[TRADEMARK_POLICY.md](TRADEMARK_POLICY.md)

DaemonERP 是独立维护的衍生项目，与 BlueSeer LLC 无隶属或背书关系。原始版权、许可证、第三方授权信息及上游署名继续保留；BlueSeer 名称与 Logo 不作为 DaemonERP 的独立品牌使用。

本次改造保留完整 Git 提交历史、作者、时间和标签，不重新初始化仓库，不修改历史提交。品牌与技术标识的保留/迁移清单见 [docs/brand-compatibility.md](docs/brand-compatibility.md)。
