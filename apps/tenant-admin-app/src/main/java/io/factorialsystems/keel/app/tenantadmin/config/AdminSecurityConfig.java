package io.factorialsystems.keel.app.tenantadmin.config;

import io.factorialsystems.keel.security.KeelJwtAuthoritiesConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Single-issuer resource server: the keel-admin realm only. No dynamic resolution. Method security
 * is on so the controller's per-endpoint {@code @PreAuthorize} (role AND scope) is enforced (§8).
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
class AdminSecurityConfig {

  @Bean
  SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
    http.authorizeHttpRequests(
            a ->
                a.requestMatchers("/actuator/health", "/actuator/info")
                    .permitAll()
                    .anyRequest()
                    .authenticated())
        .oauth2ResourceServer(o -> o.jwt(jwt -> jwt.jwtAuthenticationConverter(converter())))
        .csrf(AbstractHttpConfigurer::disable);
    return http.build();
  }

  private JwtAuthenticationConverter converter() {
    JwtAuthenticationConverter c = new JwtAuthenticationConverter();
    c.setJwtGrantedAuthoritiesConverter(new KeelJwtAuthoritiesConverter());
    return c;
  }
}
