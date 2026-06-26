package io.factorialsystems.keel.persistence;

import io.factorialsystems.keel.money.Asset;
import io.factorialsystems.keel.money.AssetClass;
import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;

/**
 * Maps an {@link Asset} to/from its text code in one column. Money itself spans two columns
 * (minor_units + asset_code) and is assembled in mappers, not here. The default branch is a
 * placeholder until an asset registry supplies scale/class.
 */
public class AssetTypeHandler extends BaseTypeHandler<Asset> {

  @Override
  public void setNonNullParameter(PreparedStatement ps, int i, Asset parameter, JdbcType jdbcType)
      throws SQLException {
    ps.setString(i, parameter.code());
  }

  @Override
  public Asset getNullableResult(ResultSet rs, String columnName) throws SQLException {
    return fromCode(rs.getString(columnName));
  }

  @Override
  public Asset getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
    return fromCode(rs.getString(columnIndex));
  }

  @Override
  public Asset getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
    return fromCode(cs.getString(columnIndex));
  }

  private static Asset fromCode(String code) {
    if (code == null) return null;

    return switch (code) {
      case "NGN" -> Asset.NGN;
      case "eNGN" -> Asset.E_NGN;
      case "cNGN" -> Asset.C_NGN;
      default -> new Asset(code, AssetClass.FIAT, 2);
    };
  }
}
