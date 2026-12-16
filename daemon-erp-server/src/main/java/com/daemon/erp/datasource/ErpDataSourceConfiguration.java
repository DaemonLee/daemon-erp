package com.daemon.erp.datasource;

import com.daemon.erp.legacy.adapter.NativeSiteQueryAdapter;
import com.daemon.erp.legacy.port.LegacySiteQueryPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * ERP 数据源装配。默认 enabled=false，不创建数据源、不初始化原生上下文。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ErpDataSourceProperties.class)
public class ErpDataSourceConfiguration {

    @Bean
    public ErpDatabaseStatus erpDatabaseStatus() {
        return new ErpDatabaseStatus();
    }

    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(prefix = "daemon.erp.datasource", name = "enabled", havingValue = "true")
    public ErpDataSourceManager erpDataSourceManager(ErpDataSourceProperties properties,
                                                     ErpDatabaseStatus status) {
        return ErpDataSourceManager.start(properties, status);
    }

    @Bean
    @ConditionalOnProperty(prefix = "daemon.erp.datasource", name = "enabled", havingValue = "true")
    public LegacySiteQueryPort legacySiteQueryPort(ErpDataSourceManager manager) {
        return new NativeSiteQueryAdapter(manager.context());
    }
}
