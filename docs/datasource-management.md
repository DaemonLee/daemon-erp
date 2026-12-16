# ERP 数据源与连接管理（阶段 2.3）

本轮在 daemon-erp-server 中建立单一 ERP 数据源配置与连接管理，并通过阶段 2.2 的原生兼容层完成真实只读查询。默认不启用，不影响无数据库启动。

## 1. 架构

```text
application.yml / 环境变量 / 外部配置
        ↓
ErpDataSourceProperties（类型、连接池、超时）
        ↓
ErpDataSourceConfiguration（enabled=true 时装配）
        ↓
ErpDataSourceManager（DBCP2 连接池、表校验、开发实例锁、状态）
        ↓
LegacyRuntimeContext（MainFrame 静态状态保存/恢复、串行调用）
        ↓
NativeSiteQueryAdapter → admData.getSiteMstr
```

- 未启用时：只创建 `ErpDatabaseStatus`（DISABLED），不创建数据源、不初始化原生上下文。
- 启用时：启动阶段校验配置、SQLite 文件/表或 MySQL 连接与表，失败直接终止启动。
- Controller 仍只依赖 `LegacySiteQueryPort` 边界，不直接接触原生类；本轮未新增业务 HTTP 接口。

## 2. 配置项

| 配置 | 环境变量 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `daemon.erp.datasource.enabled` | `DAEMON_ERP_DATASOURCE_ENABLED` | `false` | 是否启用 ERP 数据库访问 |
| `daemon.erp.datasource.type` | `DAEMON_ERP_DATASOURCE_TYPE` | `sqlite` | `sqlite` / `mysql` |
| `daemon.erp.datasource.connect-timeout` | `DAEMON_ERP_DATASOURCE_CONNECT_TIMEOUT` | `5s` | 连接/获取超时 |
| `daemon.erp.datasource.pool.max-size` | `DAEMON_ERP_DATASOURCE_POOL_MAX_SIZE` | `5` | 最大连接数 |
| `daemon.erp.datasource.pool.min-idle` | `DAEMON_ERP_DATASOURCE_POOL_MIN_IDLE` | `1` | 最小空闲连接 |
| `daemon.erp.datasource.pool.max-wait` | `DAEMON_ERP_DATASOURCE_POOL_MAX_WAIT` | `5s` | 获取连接最大等待 |
| `daemon.erp.datasource.sqlite.path` | `DAEMON_ERP_SQLITE_PATH` | 空 | SQLite 数据库文件绝对路径 |
| `daemon.erp.datasource.sqlite.busy-timeout` | `DAEMON_ERP_SQLITE_BUSY_TIMEOUT` | `5s` | SQLite busy_timeout |
| `daemon.erp.datasource.mysql.url` | `DAEMON_ERP_MYSQL_URL` | 空 | `jdbc:mysql://...` |
| `daemon.erp.datasource.mysql.username` | `DAEMON_ERP_MYSQL_USERNAME` | 空 | MySQL 用户名 |
| `daemon.erp.datasource.mysql.password` | `DAEMON_ERP_MYSQL_PASSWORD` | 空 | MySQL 密码 |

外部配置文件与命令行参数按 Spring Boot 标准机制覆盖，例如：

```bash
java -jar daemon-erp-server.jar \
  --daemon.erp.datasource.enabled=true \
  --daemon.erp.datasource.type=sqlite \
  --daemon.erp.datasource.sqlite.path=/path/to/dev/instance/data/en/bsdb.db
```

仓库中不保存真实生产账号、密码或私人绝对路径；默认值均为空或安全默认。

## 3. SQLite 连接管理

- 启动前校验文件存在、可读、具有 SQLite 文件头；不存在时直接失败，不调用 JDBC 创建空库。
- 使用 DBCP2 轻量池（默认 `max-size=5`，SQLite 测试建议 2），连接由原生方法 try-with-resources 关闭并归还。
- 通过连接初始化 SQL 设置 `PRAGMA busy_timeout`；不修改 Journal Mode、外键约束等持久化/业务参数。
- 校验必要表：`user_mstr`、`menu_mstr`、`menu_tree`、`perm_mstr`、`site_mstr`、`item_mstr`、`ov_ctrl`。
- 启动、查询、关闭都不会写入、删除或重建数据库文件；测试通过 SHA-256 对比验证。

### 开发实例保护

若 SQLite 路径位于含 `.daemon-erp-instance` 标记的开发实例中，启动时会调用已有 `DevInstanceManager.tryAcquireLock`：

- 后端运行期间持有实例锁，`scripts/dev/reset.sh` 会以退出码 4 被拒绝。
- 若开发实例已被其他进程（如 Swing）占用，后端启动失败并提示实例正在使用。
- 数据源关闭时释放锁。
- 因此当前**不支持** Spring Boot 与 Swing 同时访问同一开发实例，这是明确的互斥限制。

## 4. MySQL 连接管理

- 使用 Boot 管理的 `com.mysql:mysql-connector-j`，不引入第二个 MySQL 驱动。
- 使用 DBCP2 连接池：`maxTotal`、`minIdle`、`maxWaitMillis`、`validationQuery=SELECT 1`、空闲检测、默认自动提交。
  原生 `MainFrame.ds` 的字段类型固定为 DBCP2 `BasicDataSource`，HikariCP 无法直接赋值；在不修改原生 JAR 的前提下复用已有 DBCP2 是唯一安全的同进程方案。
- 通过连接属性设置 `connectTimeout`/`socketTimeout`；不设置 `useSSL=false`，不降低 TLS 要求。
- 启动时执行 `SELECT 1` 和必要表检查；不创建数据库、业务表，不执行迁移。
- 密码不写入日志、状态或异常消息；连接失败只返回 SQLState 级别的诊断。
- 停止时关闭连接池。

## 5. 启动与连接状态

`GET /api/system/health` 与 `/api/system/info` 语义保持不变，不对外暴露数据库状态或连接串。

内部 `ErpDatabaseStatus` 区分：

- `DISABLED`：未启用；
- `CONFIGURATION_ERROR`：配置缺失/非法；
- `CONNECTION_FAILED`：启动连接或必要表校验失败；
- `CONNECTED`：启动校验成功；
- `RUNTIME_ERROR`：运行期间获取连接失败；
- `CLOSED`：数据源已关闭。

启用但配置错误或连接失败时，应用启动失败，不会回退到其他数据库或内存数据库。

## 6. 原生兼容层接入

- `ErpDataSourceManager` 创建连接池后，通过新增的 `LegacyRuntimeContext.initialize(BasicDataSource)` 将连接池交给兼容层。
- 原生调用期间设置 `MainFrame.ds`、`remoteDB=false`、`isSSHConnected=false`，调用结束后恢复全部静态字段。
- 阶段 2.2 的全局公平锁仍保留，原生调用串行执行；连接池只提供连接获取/归还，不引入共享的非线程安全 Connection。
- 原生方法仍自行关闭 Connection；连接归还连接池。
- 不修改原生 SQL、事务提交/回滚或 MainFrame 全局状态体系。

## 7. 生命周期

1. 绑定配置并校验；
2. SQLite 校验文件/表结构，必要时获取开发实例锁；
3. 创建 DBCP2 连接池并校验连接与表；
4. 初始化原生运行上下文；
5. 状态置为 CONNECTED，应用继续启动；
6. 关闭时：清理原生上下文 → 关闭连接池 → 释放实例锁 → 状态 CLOSED。

启动失败路径会清理已创建的上下文、连接池和实例锁，不留下半初始化资源。

## 8. 测试与验证

服务端自动化测试覆盖配置、SQLite、MySQL 配置/连接池、原生集成、启动行为、实例锁协同：

- 配置：默认禁用、合法 SQLite、非法类型、缺少配置、外部/环境属性覆盖、敏感信息不进入诊断；
- SQLite：真实连接、表校验、文件缺失/损坏、连接归还、关闭拒绝、数据不修改、实例锁；
- MySQL：驱动存在、配置校验、池参数、连接失败超时、密码不泄露（当前环境无 MySQL 实例，未做真实查询）；
- 原生集成：通过统一数据源执行 `admData.getSiteMstr`，失败状态与阶段 2.2 一致。

实际结果：

- 服务端 `mvn clean test`：43 项通过，0 失败。
- 原生工程 `mvn clean test`：58 项通过，0 失败。
- 打包产物 `daemon-erp-server` 含 SQLite/MySQL 驱动、DBCP2、原生 jar、bsmf；无 Jetty/Jasper。
- 运行时验证：
  - 默认禁用启动成功，health/info 正常。
  - 通过 `DAEMON_ERP_SQLITE_PATH` 等环境变量启用 SQLite 后启动成功，health/info 正常，启动前后数据库 SHA-256 一致。
  - SQLite 文件不存在时启动退出码 1，且未创建文件。
  - 非法数据库类型启动退出码 1。
  - MySQL 连接不可达时约 1 秒内失败退出，日志与异常不包含密码。
  - 后端运行期间对受管开发实例执行 `reset` 退出码 4、数据库哈希不变；停止服务后同一 `reset` 成功，证明实例锁正常释放。
- MySQL 真实连接、查询及连接归还未执行（当前环境无可用 MySQL 实例）。

## 9. 限制与下一阶段

- 仅支持单一数据源；不支持多租户、动态切换、读写分离。
- 不实现 Spring 事务治理；原生 JDBC 事务仍由原生方法自行控制。
- 未引入连接池监控、Actuator 或数据库管理接口。
- MySQL 未完成真实连接验证，仅验证配置、驱动、连接池和失败处理。
- SQLite 连接池与 Swing 不能同时访问同一开发实例。
- 下一阶段：正式事务边界、连接泄漏指标、MySQL 实库验证、多实例隔离方案。
