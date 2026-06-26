package io.factorialsystems.keel.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.lang.NonNull;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * After authentication, pins TenantContext (tenant + schema) from the VERIFIED token issuer, so
 * schema routing cannot be spoofed by a client header. Clears the context at the end of the
 * request.
 */
public final class TenantContextFilter extends OncePerRequestFilter {

  private final TenantRegistry registry;

  public TenantContextFilter(TenantRegistry registry) {
    this.registry = registry;
  }

  @Override
  protected void doFilterInternal(
      @NonNull HttpServletRequest request,
      @NonNull HttpServletResponse response,
      @NonNull FilterChain chain)
      throws ServletException, IOException {
    boolean set = false;
    var auth = SecurityContextHolder.getContext().getAuthentication();

    if (auth instanceof JwtAuthenticationToken token) {
      String issuer = String.valueOf(token.getToken().getIssuer());

      var routing = registry.findByIssuer(issuer).filter(TenantRouting::isActive).orElse(null);
      if (routing != null) {
        TenantContext.set(routing.tenantId(), routing.schemaName());
        set = true;
      }
    }

    try {
      chain.doFilter(request, response);
    } finally {
      if (set) TenantContext.clear();
    }
  }
}
