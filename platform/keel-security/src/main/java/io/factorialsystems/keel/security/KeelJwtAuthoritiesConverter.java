package io.factorialsystems.keel.security;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/** Keel authority convention: realm_access.roles -> ROLE_* ; scope -> SCOPE_* . */
public final class KeelJwtAuthoritiesConverter
    implements Converter<Jwt, Collection<GrantedAuthority>> {

  @Override
  @SuppressWarnings("unchecked")
  public Collection<GrantedAuthority> convert(Jwt jwt) {
    List<GrantedAuthority> out = new ArrayList<>();

    Object realmAccess = jwt.getClaim("realm_access");
    if (realmAccess instanceof Map<?, ?> ra) {
      Object roles = ((Map<String, Object>) ra).get("roles");
      if (roles instanceof Collection<?> rc) {
        for (Object r : rc) out.add(new SimpleGrantedAuthority("ROLE_" + r));
      }
    }

    String scope = jwt.getClaimAsString("scope");
    if (scope != null && !scope.isBlank()) {
      for (String s : scope.split(" ")) {
        if (!s.isBlank()) out.add(new SimpleGrantedAuthority("SCOPE_" + s));
      }
    }

    return out;
  }
}
