package io.factorialsystems.keel.app.core.config;

import io.factorialsystems.keel.security.SchemaRoutingDataSource;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

/** Wraps the connection pool so every checkout is pinned to the tenant's schema. */
@Configuration
class DataSourceConfig {

  // @Primary: Boot 4 auto-configures its own DataSourceProperties alongside this one.
  @Bean
  @Primary
  @ConfigurationProperties("spring.datasource")
  DataSourceProperties dataSourceProperties() {
    return new DataSourceProperties();
  }

  @Bean
  DataSource targetDataSource(DataSourceProperties properties) {
    return properties.initializeDataSourceBuilder().build();
  }

  @Bean
  @Primary
  DataSource dataSource(DataSource targetDataSource) {
    return new SchemaRoutingDataSource(targetDataSource);
  }

  @Bean
  @Primary
  JdbcTemplate jdbcTemplate(DataSource dataSource) {
    return new JdbcTemplate(dataSource);
  }

  /**
   * Non-routed template for catalog plumbing (schema-qualified reads of routing metadata, e.g.
   * {@code catalog.tenant}). Bypasses SchemaRoutingDataSource on purpose - never use for tenant
   * business data.
   */
  @Bean
  @Qualifier("catalogJdbcTemplate")
  JdbcTemplate catalogJdbcTemplate(@Qualifier("targetDataSource") DataSource targetDataSource) {
    return new JdbcTemplate(targetDataSource);
  }
}
