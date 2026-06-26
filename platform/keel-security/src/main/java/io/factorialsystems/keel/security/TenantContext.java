package io.factorialsystems.keel.security;

/** Request-scoped tenant identity, set from the VERIFIED token issuer (never a header). */
public final class TenantContext {

  private static final ThreadLocal<String> TENANT = new ThreadLocal<>();
  private static final ThreadLocal<String> SCHEMA = new ThreadLocal<>();

  private TenantContext() {}

  public static void set(String tenantId, String schema) {
    TENANT.set(tenantId);
    SCHEMA.set(schema);
  }

  public static String tenantId() {
    return TENANT.get();
  }

  public static String schema() {
    return SCHEMA.get();
  }

  public static void clear() {
    TENANT.remove();
    SCHEMA.remove();
  }
}
