package com.usn.labhub.user.mapper;

import com.usn.labhub.user.domain.entity.asset.AssetCategoryRecord;
import com.usn.labhub.user.domain.entity.asset.AssetConversionCommandRecord;
import com.usn.labhub.user.domain.entity.asset.AssetRecord;
import com.usn.labhub.user.domain.entity.experiment.IdempotencyRow;
import com.usn.labhub.user.domain.vo.asset.AssetCategoryVO;
import com.usn.labhub.user.domain.vo.asset.AssetVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface AssetMapper {
    AssetRecord selectAssetById(@Param("id") Long id);

    AssetRecord selectAssetForUpdate(@Param("id") Long id);

    int insertAsset(AssetRecord asset);

    AssetCategoryRecord selectCategoryById(@Param("id") Long id);

    AssetCategoryRecord selectCategoryForUpdate(@Param("id") Long id);

    int insertCategory(AssetCategoryRecord category);

    List<AssetCategoryVO> selectCategories();

    AssetCategoryRecord selectCategoryByCode(@Param("code") String code);

    int updateCategory(AssetCategoryRecord category);

    int updateCategoryStatus(@Param("id") Long id, @Param("version") Integer version,
                             @Param("fromStatus") String fromStatus,
                             @Param("toStatus") String toStatus,
                             @Param("actorId") Long actorId,
                             @Param("now") LocalDateTime now);

    long countActiveAssetsByCategory(@Param("categoryId") Long categoryId);

    int updateAssetNo(@Param("id") Long id, @Param("assetNo") String assetNo);

    int updateAsset(AssetRecord asset);

    AssetVO selectAssetView(@Param("id") Long id, @Param("userId") Long userId,
                            @Param("viewAll") boolean viewAll);

    long countAssets(@Param("userId") Long userId, @Param("viewAll") boolean viewAll,
                     @Param("categoryId") Long categoryId, @Param("status") String status,
                     @Param("projectId") Long projectId,
                     @Param("responsibleUserId") Long responsibleUserId,
                     @Param("keyword") String keyword);

    List<AssetVO> selectAssets(@Param("userId") Long userId, @Param("viewAll") boolean viewAll,
                               @Param("categoryId") Long categoryId, @Param("status") String status,
                               @Param("projectId") Long projectId,
                               @Param("responsibleUserId") Long responsibleUserId,
                               @Param("keyword") String keyword,
                               @Param("sortColumn") String sortColumn,
                               @Param("sortOrder") String sortOrder,
                               @Param("offset") int offset,
                               @Param("pageSize") int pageSize);

    int countUserById(@Param("id") Long id);

    int countProjectById(@Param("id") Long id);

    int claimIdempotency(@Param("actorId") Long actorId, @Param("operation") String operation,
                         @Param("key") String key, @Param("digest") String digest,
                         @Param("now") LocalDateTime now);

    IdempotencyRow selectIdempotency(@Param("actorId") Long actorId,
                                     @Param("operation") String operation,
                                     @Param("key") String key);

    int completeIdempotency(@Param("actorId") Long actorId, @Param("operation") String operation,
                            @Param("key") String key, @Param("responseJson") String responseJson,
                            @Param("now") LocalDateTime now);

    int insertAssetAudit(@Param("assetId") Long assetId, @Param("eventType") String eventType,
                         @Param("actorId") Long actorId, @Param("actorName") String actorName,
                         @Param("occurredAt") LocalDateTime occurredAt, @Param("reason") String reason,
                         @Param("beforeStatus") String beforeStatus,
                         @Param("afterStatus") String afterStatus,
                         @Param("projectId") Long projectId, @Param("loanId") Long loanId,
                         @Param("maintenanceId") Long maintenanceId,
                         @Param("requestId") String requestId,
                         @Param("idempotencyKeyHash") String idempotencyKeyHash);

    Long selectProcurementOrderIdByBatch(@Param("batchId") Long batchId);

    int insertAssetConversionCommand(AssetConversionCommandRecord command);
}
