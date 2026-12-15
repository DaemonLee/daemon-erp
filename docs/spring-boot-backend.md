# DaemonERP Spring Boot 后端工程（阶段 2.1）

本文件记录 `daemon-erp-server` 基础工程的实际配置、命令、接口与验证范围。本阶段只建立可运行的 Spring Boot Web 基础工程，不接入原生 ERP 业务、数据库、认证权限或 Vue 前端。

## 一、技术与版本

| 项目 | 值 |
| --- | --- |
| Java | 21 |
| Spring Boot | 4.2.0（固定版本） |
| Spring Framework | 7.x（由 Spring Boot 4.2.0 管理） |
| 构建工具 | Maven |
| GroupId / ArtifactId / Version | `com.daemon.erp` / `daemon-erp-server` / `1.0.0-SNAPSHOT` |
| Web 容器 | 嵌入式 Tomcat 11.0.x |
| 默认监听 | `127.0.0.1:8080` |
| 原生 Jetty 端口 | `8088`（`apiServer` / `bsServer`） |

选择 Spring Boot 4.2.0 的原因：

- 4.2.x 为当前仍受维护的正式稳定版本线，兼容 JDK 21；
- 3.5.x 的公开 OSS 支持已于 2026 年结束，不适合作为新工程基线；
- 4.2.0 为当前 GA 版本，支持周期延续到 2028 年；
- 通过 `spring-boot-starter-parent` 固定依赖版本，避免手工维护 Spring 依赖矩阵。

## 二、目录结构

```text
daemon-erp-server/
├── pom.xml
└── src/
    ├── main/
    │   ├── java/com/daemon/erp/
    │   │   ├── DaemonErpApplication.java
    │   │   └── controller/SystemController.java
    │   └── resources/application.yml
    └── test/java/com/daemon/erp/
        └── DaemonErpApplicationTests.java
```

该工程是独立 Maven 工程，不修改根目录 `pom.xml`，不迁移原生 `src/`、`lib/`、`sf/`，也不改变原生 Swing 与 Jetty 的运行方式。

## 三、构建、测试与启动

```bash
cd daemon-erp-server

mvn clean test
mvn clean package

java -jar target/daemon-erp-server-1.0.0-SNAPSHOT.jar
```

可执行 JAR 名称：

```text
target/daemon-erp-server-1.0.0-SNAPSHOT.jar
```

## 四、运行配置

`src/main/resources/application.yml`：

```yaml
spring:
  application:
    name: daemon-erp-server

server:
  address: ${DAEMON_ERP_SERVER_ADDRESS:127.0.0.1}
  port: ${DAEMON_ERP_SERVER_PORT:8080}

logging:
  level:
    root: INFO
    com.daemon.erp: INFO

daemon-erp:
  name: DaemonERP
  version: @project.version@
```

- 默认只监听本机 `127.0.0.1`，适合本地开发。
- 通过环境变量覆盖：

```bash
DAEMON_ERP_SERVER_PORT=18080 java -jar target/daemon-erp-server-1.0.0-SNAPSHOT.jar
DAEMON_ERP_SERVER_ADDRESS=0.0.0.0 DAEMON_ERP_SERVER_PORT=18080 \
  java -jar target/daemon-erp-server-1.0.0-SNAPSHOT.jar
```

- 也可使用 Spring Boot 标准参数覆盖，例如 `--server.port=18080`。
- `daemon-erp.version` 由 Maven 资源过滤从 `project.version` 写入，不在 Java 源码中重复硬编码。
- 配置中不包含账号、密码、Token 或私人路径。

## 五、基础 HTTP 接口

### GET /api/system/health

```json
{"status":"UP"}
```

仅表示 Spring Boot HTTP 服务能够正常响应。该接口不代表数据库、原生 ERP 业务或所有依赖均正常。

### GET /api/system/info

```json
{
  "name": "DaemonERP",
  "version": "1.0.0-SNAPSHOT",
  "javaVersion": "21.0.10"
}
```

不返回环境变量、主机路径、系统凭据或其他敏感信息。

不存在的路径返回标准 HTTP 404。

## 六、与原生工程的关系

- 原生工程仍是 `com.blueseer` + Swing + 原生 SQLite/MySQL + Jetty 的独立 Maven 工程。
- `daemon-erp-server` 是新增的独立后端工程，当前不读取原生数据库，不调用原生业务类。
- 根目录 `mvn` 不会构建子工程，`daemon-erp-server` 需要单独执行 Maven 命令。
- 两套服务端口已区分：Spring Boot 默认 `8080`，原生 Jetty 默认 `8088`。

## 七、自动化测试

`DaemonErpApplicationTests` 使用 `@SpringBootTest(webEnvironment = RANDOM_PORT)`：

1. Spring Boot 上下文成功启动，并确认没有自动配置 `DataSource`。
2. `/api/system/health` 返回 HTTP 200 与 `{"status":"UP"}`。
3. `/api/system/info` 返回项目名称、版本与 Java 版本。
4. 不存在的接口返回 HTTP 404。

测试使用随机端口，不依赖开发机固定端口，也不需要数据库、Redis 或其他外部服务。

## 八、已验证范围

已实际执行：

- `mvn clean test`：4 个测试全部通过。
- `mvn clean package`：生成可执行 JAR。
- `java -jar` 默认端口 8080 启动成功。
- `curl` 验证 health、info、404 响应。
- `DAEMON_ERP_SERVER_PORT=18080` 覆盖端口启动成功。
- 停止测试进程后 8080、18080、8088 端口均释放。
- 原生工程 `mvn test`：32 个测试全部通过。

未验证：

- 数据库、Redis 及其他外部依赖接入；
- 用户认证与权限；
- Vue 前端联调；
- 原生 ERP 业务迁移与兼容层；
- Windows、Linux 实机运行；
- 生产部署、TLS、反向代理与监控。
