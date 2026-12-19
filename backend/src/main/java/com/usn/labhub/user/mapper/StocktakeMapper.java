package com.usn.labhub.user.mapper;

import com.usn.labhub.user.domain.entity.inventory.StocktakeLineRecord;
import com.usn.labhub.user.domain.entity.inventory.StocktakeRecord;
import com.usn.labhub.user.domain.entity.experiment.IdempotencyRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface StocktakeMapper {
    int insertStocktake(StocktakeRecord stocktake);

    int insertStocktakeLine(StocktakeLineRecord line);

    StocktakeRecord selectStocktake(@Param("id") Long id);

    StocktakeRecord selectStocktakeForUpdate(@Param("id") Long id);

    List<StocktakeLineRecord> selectStocktakeLines(@Param("stocktakeId") Long stocktakeId);

    long countStocktakes(@Param("status") String status);

    List<StocktakeRecord> selectStocktakeHeaders(@Param("status") String status,
                                                 @Param("offset") int offset,
                                                 @Param("pageSize") int pageSize);

    Long selectLastMovementId(@Param("batchId") Long batchId);

    int updateStocktakeLine(StocktakeLineRecord line);

    int submitStocktake(@Param("id") Long id, @Param("expectedVersion") Long expectedVersion,
                        @Param("version") Long version,
                        @Param("submittedAt") LocalDateTime submittedAt);

    int claimIdempotency(@Param("actorId") Long actorId, @Param("operation") String operation,
                         @Param("key") String key, @Param("digest") String digest,
                         @Param("now") LocalDateTime now);

    IdempotencyRow selectIdempotency(@Param("actorId") Long actorId,
                                     @Param("operation") String operation, @Param("key") String key);

    int completeIdempotency(@Param("actorId") Long actorId, @Param("operation") String operation,
                            @Param("key") String key, @Param("responseJson") String responseJson,
                            @Param("now") LocalDateTime now);
}
