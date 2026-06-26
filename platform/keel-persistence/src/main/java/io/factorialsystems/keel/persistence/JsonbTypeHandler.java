package io.factorialsystems.keel.persistence;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;
import org.apache.ibatis.type.MappedJdbcTypes;
import org.postgresql.util.PGobject;

/**
 * Maps a JSON String to/from a PostgreSQL {@code jsonb} column (event payloads).
 *
 * <p>Scoped to {@link JdbcType#OTHER} so that scanning {@code mybatis.type-handlers-package} does
 * NOT register this as the default handler for every {@code String} column (which would clobber the
 * built-in {@code StringTypeHandler}). Reference it explicitly on jsonb columns, e.g. {@code
 * #{detail, jdbcType=OTHER, typeHandler=io...JsonbTypeHandler}}.
 */
@MappedJdbcTypes(JdbcType.OTHER)
public class JsonbTypeHandler extends BaseTypeHandler<String> {

  @Override
  public void setNonNullParameter(PreparedStatement ps, int i, String parameter, JdbcType jdbcType)
      throws SQLException {
    PGobject obj = new PGobject();
    obj.setType("jsonb");
    obj.setValue(parameter);
    ps.setObject(i, obj);
  }

  @Override
  public String getNullableResult(ResultSet rs, String columnName) throws SQLException {
    return rs.getString(columnName);
  }

  @Override
  public String getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
    return rs.getString(columnIndex);
  }

  @Override
  public String getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
    return cs.getString(columnIndex);
  }
}
