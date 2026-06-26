package io.factorialsystems.keel.security;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import javax.sql.DataSource;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.lang.NonNull;

/**
 * Pins {@code search_path} to the current tenant's schema on each connection checkout (single pool,
 * schema-per-tenant - NOT a pool per tenant).
 *
 * <p>Isolation is fail-closed on both edges of the pool:
 *
 * <ul>
 *   <li><b>Checkout:</b> with a verified tenant the path is pinned to its schema; with no tenant
 *       context the path is reset to empty so an unqualified query errors rather than silently
 *       resolving against a previous tenant's schema.
 *   <li><b>Return:</b> the handed-out connection is proxied so {@code close()} clears the path
 *       before the connection goes back to the pool - a later null-context checkout cannot inherit
 *       the prior tenant's schema.
 * </ul>
 */
public final class SchemaRoutingDataSource extends DelegatingDataSource {

  /**
   * Empty search_path: unqualified identifiers resolve to nothing (only the implicit pg_catalog
   * remains), so any tenant table access without a pinned schema fails loudly.
   */
  private static final String CLEAR_SEARCH_PATH = "SET search_path TO ''";

  public SchemaRoutingDataSource(DataSource target) {
    super(target);
  }

  @Override
  @NonNull
  public Connection getConnection() throws SQLException {
    return routeConnection(super.getConnection());
  }

  @Override
  @NonNull
  public Connection getConnection(@NonNull String username, @NonNull String password)
      throws SQLException {
    return routeConnection(super.getConnection(username, password));
  }

  @NonNull
  private static Connection routeConnection(@NonNull Connection connection) throws SQLException {
    try {
      return wrap(route(connection));
    } catch (SQLException | RuntimeException e) {
      closeAfterRoutingFailure(connection, e);
      throw e;
    }
  }

  @NonNull
  private static Connection route(@NonNull Connection c) throws SQLException {
    String schema = TenantContext.schema();
    if (schema != null) {
      if (!schema.matches("[A-Za-z0-9_]+")) {
        throw new IllegalArgumentException("illegal schema name: " + schema);
      }
      execute(c, "SET search_path TO \"" + schema + "\"");
    } else {
      // No verified tenant: fail closed rather than inherit a pooled connection's path.
      execute(c, CLEAR_SEARCH_PATH);
    }
    return c;
  }

  /**
   * Wraps the connection so that returning it to the pool ({@code close()}) first clears the tenant
   * search_path. Every other call is delegated to the real connection unchanged.
   */
  @NonNull
  private static Connection wrap(@NonNull Connection target) {
    InvocationHandler handler =
        (proxy, method, args) -> {
          if ("close".equals(method.getName())
              && method.getParameterCount() == 0
              && !target.isClosed()) {
            resetQuietly(target);
          }
          try {
            return method.invoke(target, args);
          } catch (InvocationTargetException e) {
            throw e.getCause();
          }
        };
    return (Connection)
        Proxy.newProxyInstance(
            SchemaRoutingDataSource.class.getClassLoader(),
            new Class<?>[] {Connection.class},
            handler);
  }

  private static void execute(@NonNull Connection c, @NonNull String sql) throws SQLException {
    try (Statement st = c.createStatement()) {
      st.execute(sql);
    }
  }

  /** Best-effort reset on return; never mask the application's own close(). */
  private static void resetQuietly(@NonNull Connection c) {
    try {
      execute(c, CLEAR_SEARCH_PATH);
    } catch (SQLException ignored) {
      // Connection may already be broken; the pool will discard it.
    }
  }

  private static void closeAfterRoutingFailure(Connection connection, Exception routingFailure) {
    try {
      connection.close();
    } catch (SQLException closeFailure) {
      routingFailure.addSuppressed(closeFailure);
    }
  }
}
