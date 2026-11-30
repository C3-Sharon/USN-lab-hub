package com.usn.labhub.user.mapper;

import com.usn.labhub.user.domain.entity.asset.AssetCategoryRecord;
import com.usn.labhub.user.domain.entity.asset.AssetRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AssetMapper {
    AssetRecord selectAssetById(@Param("id") Long id);

    AssetRecord selectAssetForUpdate(@Param("id") Long id);

    int insertAsset(AssetRecord asset);

    AssetCategoryRecord selectCategoryById(@Param("id") Long id);

    AssetCategoryRecord selectCategoryForUpdate(@Param("id") Long id);

    int insertCategory(AssetCategoryRecord category);
}
