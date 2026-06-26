package io.factorialsystems.keel.app.core;

import org.apache.ibatis.annotations.Mapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * DATA PLANE deployable. Least-privilege DB role: no DDL, no cross-tenant access. Multi-realm:
 * tokens are validated per-request against the tenant registry; the tenant module is deliberately
 * NOT on this classpath.
 */
@SpringBootApplication(scanBasePackages = "io.factorialsystems.keel")
@MapperScan(basePackages = "io.factorialsystems.keel", annotationClass = Mapper.class)
public class CoreFinancialApplication {
  public static void main(String[] args) {
    SpringApplication.run(CoreFinancialApplication.class, args);
  }
}
