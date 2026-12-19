package com.usn.labhub.user.mapper;

import com.usn.labhub.user.domain.entity.inventory.StocktakeLineRecord;
import com.usn.labhub.user.domain.entity.inventory.StocktakeRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface StocktakeMapper {
    int insertStocktake(StocktakeRecord stocktake);

    int insertStocktakeLine(StocktakeLineRecord line);

    StocktakeRecord selectStocktake(@Param("id") Long id);

    StocktakeRecord selectStocktakeForUpdate(@Param("id") Long id);

    List<StocktakeLineRecord> selectStocktakeLines(@Param("stocktakeId") Long stocktakeId);
}
