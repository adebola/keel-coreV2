package io.factorialsystems.keel.app.core.config;

import io.factorialsystems.keel.security.RegistryAuthenticationManagerResolver;
import io.factorialsystems.keel.security.TenantContextFilter;
import io.factorialsystems.keel.security.TenantRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;

/** Multi-realm resource server: issuer resolved per request; tenant context pinned after auth. */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
class DataPlaneSecurityConfig {

  @Bean
  SecurityFilterChain filterChain(
      HttpSecurity http,
      RegistryAuthenticationManagerResolver resolver,
      TenantContextFilter tenantContextFilter)
      throws Exception {
    http.authorizeHttpRequests(
            a ->
                a.requestMatchers("/actuator/health", "/actuator/info")
                    .permitAll()
                    .anyRequest()
                    .authenticated())
        .oauth2ResourceServer(o -> o.authenticationManagerResolver(resolver))
        .addFilterAfter(tenantContextFilter, BearerTokenAuthenticationFilter.class)
        .csrf(AbstractHttpConfigurer::disable);
    return http.build();
  }

  @Bean
  RegistryAuthenticationManagerResolver registryAuthenticationManagerResolver(
      TenantRegistry registry) {
    return new RegistryAuthenticationManagerResolver(registry);
  }

  @Bean
  TenantContextFilter tenantContextFilter(TenantRegistry registry) {
    return new TenantContextFilter(registry);
  }
}
