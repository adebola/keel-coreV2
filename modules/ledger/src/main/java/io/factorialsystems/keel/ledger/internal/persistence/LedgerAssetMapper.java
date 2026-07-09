package io.factorialsystems.keel.ledger.internal.persistence;

import org.apache.ibatis.annotations.Arg;
import org.apache.ibatis.annotations.ConstructorArgs;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * Read access to the governed per-tenant asset registry (FR-2.10.5). The registry - not the code
 * string - is the source of an asset's class and scale.
 */
@Mapper
public interface LedgerAssetMapper {

  record AssetRow(String code, String assetClass, int scale) {}

  @Select("SELECT code, asset_class, scale FROM ledger_asset WHERE code = #{code}")
  @ConstructorArgs({
    @Arg(column = "code", javaType = String.class),
    @Arg(column = "asset_class", javaType = String.class),
    @Arg(column = "scale", javaType = int.class)
  })
  AssetRow findByCode(@Param("code") String code);
}
