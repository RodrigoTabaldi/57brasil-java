package com.brasil57.infrastructure.db;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.util.HashMap;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.flyway.FlywayDataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.datasource.LazyConnectionDataSourceProxy;
import org.springframework.lang.Nullable;

@Configuration
public class DataSourceConfig {

    @Bean(name = "primaryDataSource")
    @FlywayDataSource
    public DataSource primaryDataSource(
            @Value("${brasil57.db.default:}") String defaultConn,
            @Value("${spring.datasource.url:}") String springUrl,
            @Value("${spring.datasource.username:brasil57}") String springUser,
            @Value("${spring.datasource.password:}") String springPass,
            @Value("${brasil57.db.pool-max:20}") int poolMax) {
        if (defaultConn != null && !defaultConn.isBlank()) {
            HikariConfig cfg = PostgresConnectionStringParser.toHikariConfig(defaultConn, "brasil57-primary", poolMax, 15);
            cfg.addDataSourceProperty("socketTimeout", "15");
            return new HikariDataSource(cfg);
        }
        HikariConfig cfg = new HikariConfig();
        cfg.setPoolName("brasil57-primary");
        cfg.setJdbcUrl(springUrl);
        cfg.setUsername(springUser);
        cfg.setPassword(springPass);
        cfg.setMaximumPoolSize(poolMax);
        cfg.setConnectionTimeout(15_000L);
        return new HikariDataSource(cfg);
    }

    @Bean(name = "replicaDataSource")
    @Nullable
    public DataSource replicaDataSource(
            @Value("${brasil57.db.catalog-replica:}") String replicaConn,
            @Value("${brasil57.db.replica-pool-max:10}") int replicaPoolMax) {
        if (replicaConn == null || replicaConn.isBlank()) {
            return null;
        }
        HikariConfig cfg = PostgresConnectionStringParser.toHikariConfig(replicaConn, "brasil57-replica", replicaPoolMax, 2);
        cfg.setInitializationFailTimeout(-1);
        cfg.setReadOnly(true);
        return new HikariDataSource(cfg);
    }

    @Bean
    @Primary
    public DataSource dataSource(
            @Qualifier("primaryDataSource") DataSource primaryDataSource,
            @Nullable @Qualifier("replicaDataSource") DataSource replicaDataSource) {
        CatalogRoutingDataSource routing = new CatalogRoutingDataSource();
        Map<Object, Object> targets = new HashMap<>();
        targets.put(DataSourceType.PRIMARY, primaryDataSource);
        if (replicaDataSource != null) {
            targets.put(DataSourceType.REPLICA, replicaDataSource);
        }
        routing.setTargetDataSources(targets);
        routing.setDefaultTargetDataSource(primaryDataSource);
        routing.afterPropertiesSet();
        return new LazyConnectionDataSourceProxy(routing);
    }
}
