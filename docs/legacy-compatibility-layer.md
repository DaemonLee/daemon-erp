# 原生 Java 兼容层（阶段 2.2）

本文说明 daemon-erp-server 与原生 DaemonERP/BlueSeer Java 工程之间的最小调用边界、依赖方式和限制。本轮不迁移业务模块，不新增对外业务 HTTP 接口。

## 1. 依赖关系与选择依据

`daemon-erp-server` 不复制原生源码，也不把 `lib/` 整体加入 classpath。依赖分为三类：

| 依赖 | 用途 | 引入方式 |
| --- | --- | --- |
| `com.daemon.erp:daemon-erp:1.0.0-SNAPSHOT` | 原生 `com.blueseer.*` 业务类 | 构建原生制品后安装到本地仓库；使用生成的空 POM，避免传递整棵原生依赖树 |
| `com.blueseer.bsmf:bsmf:1.0` | `bsmf.MainFrame` 静态运行上下文 | 由 `lib/bsmf.jar` 安装到本地仓库 |
| `sqlite-jdbc 3.49.1.0` | 原生 SQLite 查询 | 显式依赖 |
| `commons-dbcp2 2.7.0` + `commons-pool2 2.11.1` | `MainFrame.ds` 字段类型及其连接路径 | 显式依赖 |
| `com.github.mwiede:jsch 0.2.23` | 原生 `admData` 方法签名/校验引用的 SSH 类型 | 实测类加载所需 |
| `com.hierynomus:sshj 0.39.0` | 原生 `admData` 方法签名/校验引用的 SSH 类型 | 实测类加载所需 |
| `com.fasterxml.jackson.core:jackson-databind 2.21.0` | 原生 `admData`/`BlueSeerUtils` 使用的 Jackson 2 API | 显式依赖，与 Boot 管理的 annotations 2.21 对齐 |

实测过程：仅加入原生制品、`bsmf`、SQLite、DBCP 后，类加载依次缺少 `com.jcraft.jsch.JSchException`、`net.schmizz.sshj...HostKeyVerifier`、`com.fasterxml.jackson.core.type.TypeReference`；补齐上述最小依赖后，真实查询通过。

### 已确认的依赖边界

- 未引入原生 Jetty、JasperReports、`javax.servlet`、日志实现或完整 `lib/`。
- Spring Boot 4 使用 Tomcat + Jakarta Servlet；测试断言 `org.eclipse.jetty.server.Server` 与 `javax.servlet.Servlet` 均不在 classpath。
- Spring Boot Web 使用 Jackson 3（`tools.jackson`）；原生调用使用 Jackson 2（`com.fasterxml.jackson`）。两者包名不同，可共存；Jackson 2 annotations 由 Boot 管理为 2.21。
- Spring Boot 使用 logback/slf4j；未引入原生 `slf4j-simple` 或 log4j core。
- MySQL 驱动未加入本轮运行依赖；本轮只支持 SQLite 单实例上下文。

## 2. 制品构建与依赖顺序

首次构建或在原生源码变更后执行：

```bash
scripts/dev/install-legacy-artifacts.sh
```

该脚本实际执行：

1. `mvn -B -DskipTests package` 构建 `target/daemon-erp.jar`；
2. 以 `install:install-file -DgeneratePom=true` 安装原生 jar；
3. 以同样方式安装 `lib/bsmf.jar`。

随后可独立构建服务端：

```bash
mvn -f daemon-erp-server/pom.xml clean test
mvn -f daemon-erp-server/pom.xml clean package
```

服务端 POM 对原生制品保留通配排除，即使本地仓库中的原生 POM 被替换为完整 POM，也不会把原生依赖树传递进 Spring Boot。

## 3. 兼容层结构

```text
com.daemon.erp.legacy
├── port/LegacySiteQueryPort.java          # 独立端口，Controller 只依赖此接口
├── adapter/NativeSiteQueryAdapter.java    # 唯一接触原生 admData 的适配器
├── context/LegacyRuntimeContext.java      # 单一实例上下文、串行锁、状态保存恢复
├── context/LegacyInstanceConfig.java      # SQLite 文件校验
├── context/LegacyContextNotInitializedException.java
├── context/LegacyInvocationException.java
└── model/LegacySite.java, LegacyQueryResult.java
```

- `LegacySite` 与 `LegacyQueryResult` 是独立模型，不暴露 `admData.site_mstr`。
- `LegacyQueryResult.Status` 区分 `SUCCESS`、`NOT_FOUND`、`FAILURE`。
- 当前没有 Controller 依赖兼容层，也没有新增业务 HTTP 接口。
- 兼容层类不注册为 Spring Bean，默认应用启动不会加载原生业务类或 MainFrame 上下文。

## 4. 原生运行上下文

原生 `admData.getSiteMstr` 从 `bsmf.MainFrame` 静态字段读取 `ds/url/db/user/pass/remoteDB/isSSHConnected`，并通过 `BlueSeerUtils` 使用 `MainFrame.tags` 生成消息。

`LegacyRuntimeContext` 的处理方式：

1. 仅允许一个活动上下文；第二次初始化直接拒绝。
2. 所有原生调用通过进程内公平 `ReentrantLock` 串行执行。
3. 每次调用前保存 `ds/url/db/user/pass/remoteDB/isSSHConnected/tags`，设置 SQLite 参数后调用原生方法；无论成功、业务失败或抛出异常，均在 `finally` 中恢复。
4. 设置 `remoteDB=false`、`isSSHConnected=false`，不进入原生远程调用分支。
5. 设置 `ds=null`，让原生方法使用 `DriverManager`，连接由原生 try-with-resources 关闭；本轮不创建连接池。
6. 不启动 Swing，不执行交互式登录，不依赖图形环境；日志不输出口令。
7. 配置只接受存在、可读且带 SQLite 文件头的数据库；不创建空库。

限制：原生代码仍依赖 MainFrame 全局静态字段。本层保证自身调用串行且调用后恢复，但无法约束同进程中其他直接修改 MainFrame 的原生代码，也不声明通用线程安全或多租户隔离。

## 5. 最小真实业务调用

实际调用原生方法：`admData.getSiteMstr(String[])`（站点/工厂组织主数据只读查询）。

适配结果：

- `m[0] == "0"` → `SUCCESS`，转换为 `LegacySite(siteId, description, city, state, country, phone, website)`；
- 原生消息等于 `getMessageTag(1001)` → `NOT_FOUND`；
- 其他错误状态 → `FAILURE`，保留原生诊断消息；
- 原生执行异常 → `LegacyInvocationException`；
- 未初始化上下文 → `LegacyContextNotInitializedException`。

未编写 SQL 替代原生查询，未写业务数据，未新增 REST 接口。

## 6. 测试与验证

服务端测试（`daemon-erp-server/src/test/java`）：

| 测试 | 覆盖 |
| --- | --- |
| `LegacySiteQueryAdapterTest`（4） | 无头环境真实查询、模型转换、未知站点、SQL 错误失败状态 |
| `LegacyRuntimeContextTest`（5） | 未初始化拒绝、单活动上下文、异常后状态恢复、并发串行、非法配置拒绝 |
| `DaemonErpApplicationTests`（5） | 无数据源启动、health/info、404、无 Jetty/javax.servlet、上下文非自动 Bean |

验证结果：

- 原生工程：`mvn clean test` 58 项通过；`mvn clean package` 成功。
- 服务端：`mvn clean test` 14 项通过；`mvn clean package` 成功。
- 服务端依赖树：仅包含上表依赖；无 Jetty、Jasper、javax.servlet。
- Spring Boot 构建产物实际启动，`/api/system/health`、`/api/system/info` 正常，随后停止测试进程。

## 7. 下一阶段需要解决的问题

1. 正式数据源管理：连接池、SQLite/MySQL 选择、只读/读写边界。
2. 事务边界与 Spring 事务管理，避免与原生 try-with-resources 连接混用。
3. 多实例或多租户隔离：当前全局静态字段与单一锁不具备该能力。
4. 扩大原生方法迁移范围时，逐项分析 MainFrame 全局状态、远程调用和线程安全。
5. 统一 Jackson 2/3 边界，评估后续是否移除原生 Jackson 2 依赖。
