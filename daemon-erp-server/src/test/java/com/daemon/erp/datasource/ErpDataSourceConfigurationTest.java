package com.daemon.erp.datasource;

import com.daemon.erp.legacy.model.LegacyQueryResult;
import com.daemon.erp.legacy.port.LegacySiteQueryPort;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.mock.env.MockEnvironment;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 数据源配置装配、启动行为和外部属性覆盖测试。
 */
class ErpDataSourceConfigurationTest {

    @TempDir
    Path tempDir;

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(ErpDataSourceConfiguration.class);

    @Test
    void disabledByDefaultStartsWithoutDataSourceOrLegacyContext() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(ErpDataSourceManager.class);
            assertThat(context).doesNotHaveBean(LegacySiteQueryPort.class);
            assertThat(context.getBeansOfType(DataSource.class)).isEmpty();
            assertEquals(ErpDatabaseStatus.State.DISABLED,
                    context.getBean(ErpDatabaseStatus.class).state());
        });
    }

    @Test
    void validSqliteConfigurationStartsAndServesNativeQuery() throws Exception {
        Path database = ErpDataSourceTestSupport.copyDatabase(tempDir);

        runner.withPropertyValues(
                        "daemon.erp.datasource.enabled=true",
                        "daemon.erp.datasource.type=sqlite",
                        "daemon.erp.datasource.sqlite.path=" + database)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(ErpDataSourceManager.class);
                    assertThat(context).hasSingleBean(LegacySiteQueryPort.class);
                    assertThat(context.getBeansOfType(DataSource.class)).isEmpty();
                    assertEquals(ErpDatabaseStatus.State.CONNECTED,
                            context.getBean(ErpDatabaseStatus.class).state());

                    LegacyQueryResult<?> result = context.getBean(LegacySiteQueryPort.class)
                            .findSite("1000");
                    assertEquals(LegacyQueryResult.Status.SUCCESS, result.status());
                });
    }

    @Test
    void invalidDatabaseTypeFailsStartup() {
        runner.withPropertyValues(
                        "daemon.erp.datasource.enabled=true",
                        "daemon.erp.datasource.type=oracle",
                        "daemon.erp.datasource.sqlite.path=" + tempDir.resolve("unused.db"))
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void missingSqlitePathFailsStartup() {
        runner.withPropertyValues(
                        "daemon.erp.datasource.enabled=true",
                        "daemon.erp.datasource.type=sqlite")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertTrue(failureText(context.getStartupFailure()).contains("sqlite.path"));
                });
    }

    @Test
    void missingSqliteFileFailsStartupWithoutCreatingFile() throws Exception {
        Path missing = tempDir.resolve("missing.db");
        runner.withPropertyValues(
                        "daemon.erp.datasource.enabled=true",
                        "daemon.erp.datasource.type=sqlite",
                        "daemon.erp.datasource.sqlite.path=" + missing)
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertTrue(failureText(context.getStartupFailure()).contains("SQLite"));
                });
        assertFalse(Files.exists(missing), "启动失败不得创建空数据库文件");
    }

    @Test
    void missingMysqlConfigurationFailsStartup() {
        runner.withPropertyValues(
                        "daemon.erp.datasource.enabled=true",
                        "daemon.erp.datasource.type=mysql")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertTrue(failureText(context.getStartupFailure()).contains("mysql"));
                });
    }

    @Test
    void externalPropertyValuesOverrideDefaults() throws Exception {
        Path database = ErpDataSourceTestSupport.copyDatabase(tempDir);

        runner.withPropertyValues(
                        "daemon.erp.datasource.enabled=true",
                        "daemon.erp.datasource.type=sqlite",
                        "daemon.erp.datasource.sqlite.path=" + database,
                        "daemon.erp.datasource.pool.max-size=3")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(ErpDataSourceManager.class);
                });
    }

    @Test
    void environmentStylePropertiesBindToDatasourceConfiguration() throws Exception {
        Path database = ErpDataSourceTestSupport.copyDatabase(tempDir);
        MockEnvironment environment = new MockEnvironment();
        environment.getPropertySources().addFirst(new SystemEnvironmentPropertySource(
                StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                Map.of(
                        "DAEMON_ERP_DATASOURCE_ENABLED", "true",
                        "DAEMON_ERP_DATASOURCE_TYPE", "sqlite",
                        "DAEMON_ERP_DATASOURCE_SQLITE_PATH", database.toString(),
                        "DAEMON_ERP_DATASOURCE_POOL_MAX_SIZE", "2")));

        ErpDataSourceProperties properties = Binder.get(environment)
                .bind("daemon.erp.datasource", Bindable.of(ErpDataSourceProperties.class))
                .orElseThrow(() -> new AssertionError("环境变量未绑定到数据源配置"));

        assertTrue(properties.isEnabled());
        assertEquals(ErpDataSourceType.SQLITE, properties.getType());
        assertEquals(database.toString(), properties.getSqlite().getPath());
        assertEquals(2, properties.getPool().getMaxSize());
    }

    private static String failureText(Throwable failure) {
        StringBuilder sb = new StringBuilder();
        Throwable current = failure;
        while (current != null) {
            if (current.getMessage() != null) {
                sb.append(current.getMessage()).append(' ');
            }
            current = current.getCause();
        }
        return sb.toString();
    }
}
