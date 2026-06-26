package io.factorialsystems.keel.app.tenantadmin;

import org.apache.ibatis.annotations.Mapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * CONTROL PLANE deployable. Privileged DB role (DDL) + Keycloak-admin for provisioning. Spring-Boot
 * Flyway migrates the CATALOG schema at startup; tenant schemas are migrated programmatically
 * (provisioner + fan-out runner), not at boot.
 */
@SpringBootApplication(scanBasePackages = "io.factorialsystems.keel")
@MapperScan(basePackages = "io.factorialsystems.keel", annotationClass = Mapper.class)
public class TenantAdminApplication {
  public static void main(String[] args) {
    SpringApplication.run(TenantAdminApplication.class, args);
  }
}
