package io.factorialsystems.keel.security;

import com.nimbusds.jwt.JWTParser;
import jakarta.servlet.http.HttpServletRequest;
import java.text.ParseException;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationManagerResolver;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationProvider;

/**
 * Per-request resolution of the right AuthenticationManager for a multi-realm (realm-per-tenant)
 * deployment. Reads the token's issuer, checks the registry EVERY request (so suspension is
 * enforced immediately), and caches only the decoder/JWKS per issuer. Crypto verification is still
 * performed in full.
 */
public final class RegistryAuthenticationManagerResolver
    implements AuthenticationManagerResolver<HttpServletRequest> {

  private final TenantRegistry registry;
  private final ConcurrentHashMap<String, AuthenticationManager> managers =
      new ConcurrentHashMap<>();

  public RegistryAuthenticationManagerResolver(TenantRegistry registry) {
    this.registry = registry;
  }

  @Override
  public AuthenticationManager resolve(HttpServletRequest request) {
    String issuer = issuerOf(bearer(request));
    registry
        .findByIssuer(issuer)
        .filter(TenantRouting::isActive)
        .orElseThrow(() -> new InvalidBearerTokenException("Unknown or inactive tenant issuer"));
    return managers.computeIfAbsent(issuer, RegistryAuthenticationManagerResolver::build);
  }

  private static String bearer(HttpServletRequest request) {
    String header = request.getHeader("Authorization");
    if (header == null || !header.startsWith("Bearer ")) {
      throw new InvalidBearerTokenException("Missing bearer token");
    }
    return header.substring(7);
  }

  private static String issuerOf(String token) {
    try {
      return JWTParser.parse(token).getJWTClaimsSet().getIssuer();
    } catch (ParseException e) {
      throw new InvalidBearerTokenException("Malformed token");
    }
  }

  private static AuthenticationManager build(String issuer) {
    NimbusJwtDecoder decoder = NimbusJwtDecoder.withIssuerLocation(issuer).build();
    JwtAuthenticationProvider provider = new JwtAuthenticationProvider(decoder);
    JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
    converter.setJwtGrantedAuthoritiesConverter(new KeelJwtAuthoritiesConverter());
    provider.setJwtAuthenticationConverter(converter);
    return new ProviderManager(provider);
  }
}
