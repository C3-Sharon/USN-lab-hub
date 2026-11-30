package com.usn.labhub.user.mapper;

import com.usn.labhub.user.domain.entity.asset.AssetCategoryRecord;
import com.usn.labhub.user.domain.entity.asset.AssetConversionCommandRecord;
import com.usn.labhub.user.domain.entity.asset.AssetLoanRecord;
import com.usn.labhub.user.domain.entity.asset.AssetMaintenanceRecord;
import com.usn.labhub.user.domain.entity.asset.AssetRecord;
import com.usn.labhub.user.domain.entity.experiment.IdempotencyRow;
import com.usn.labhub.user.domain.vo.asset.AssetCategoryVO;
import com.usn.labhub.user.domain.vo.asset.AssetVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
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

    int insertAssetLoan(AssetLoanRecord loan);

    AssetLoanRecord selectAssetLoanById(@Param("id") Long id);

    AssetLoanRecord selectAssetLoanForUpdate(@Param("id") Long id);

    String selectUsernameById(@Param("id") Long id);

    String selectProjectNameById(@Param("id") Long id);

    LocalDateTime selectCurrentTimestamp();

    int countProjectMember(@Param("projectId") Long projectId, @Param("userId") Long userId);

    int cancelAssetLoan(@Param("id") Long id, @Param("version") Integer version,
                        @Param("cancelReason") String cancelReason,
                        @Param("canceledBy") Long canceledBy,
                        @Param("canceledAt") LocalDateTime canceledAt,
                        @Param("actorId") Long actorId, @Param("now") LocalDateTime now);

    int handoverAssetLoan(@Param("id") Long id, @Param("version") Integer version,
                          @Param("condition") String condition,
                          @Param("handedOverBy") Long handedOverBy,
                          @Param("handedOverAt") LocalDateTime handedOverAt,
                          @Param("actorId") Long actorId, @Param("now") LocalDateTime now);

    int requestReturnAssetLoan(@Param("id") Long id, @Param("version") Integer version,
                               @Param("condition") String condition,
                               @Param("note") String note,
                               @Param("requestedAt") LocalDateTime requestedAt,
                               @Param("actorId") Long actorId, @Param("now") LocalDateTime now);

    int confirmReturnAssetLoan(@Param("id") Long id, @Param("version") Integer version,
                               @Param("acceptedCondition") String acceptedCondition,
                               @Param("acceptedNote") String acceptedNote,
                               @Param("acceptedBy") Long acceptedBy,
                               @Param("acceptedAt") LocalDateTime acceptedAt,
                               @Param("actorId") Long actorId, @Param("now") LocalDateTime now);

    int updateAssetStatus(@Param("id") Long id, @Param("version") Integer version,
                          @Param("fromStatus") String fromStatus,
                          @Param("toStatus") String toStatus,
                          @Param("actorId") Long actorId, @Param("now") LocalDateTime now);

    int recoverAsset(@Param("id") Long id, @Param("version") Integer version,
                     @Param("disposition") String disposition,
                     @Param("location") String location, @Param("notes") String notes,
                     @Param("actorId") Long actorId, @Param("now") LocalDateTime now);

    int insertAssetMaintenance(AssetMaintenanceRecord maintenance);

    long countReadyAssetMedia(@Param("assetId") Long assetId,
                              @Param("mediaIds") List<Long> mediaIds);

    int insertAssetLoanMedia(@Param("loanId") Long loanId,
                             @Param("mediaId") Long mediaId,
                             @Param("role") String role);

    List<Long> selectLoanMediaIds(@Param("loanId") Long loanId, @Param("role") String role);

    long countAssetLoans(@Param("userId") Long userId, @Param("viewAll") boolean viewAll,
                         @Param("status") String status, @Param("assetId") Long assetId,
                         @Param("borrowerUserId") Long borrowerUserId,
                         @Param("projectId") Long projectId,
                         @Param("overdue") Boolean overdue,
                         @Param("dueAtFrom") LocalDateTime dueAtFrom,
                         @Param("dueAtTo") LocalDateTime dueAtTo,
                         @Param("keyword") String keyword,
                         @Param("now") LocalDateTime now);

    List<AssetLoanRecord> selectAssetLoans(@Param("userId") Long userId,
                                           @Param("viewAll") boolean viewAll,
                                           @Param("status") String status,
                                           @Param("assetId") Long assetId,
                                           @Param("borrowerUserId") Long borrowerUserId,
                                           @Param("projectId") Long projectId,
                                           @Param("overdue") Boolean overdue,
                                           @Param("dueAtFrom") LocalDateTime dueAtFrom,
                                           @Param("dueAtTo") LocalDateTime dueAtTo,
                                           @Param("keyword") String keyword,
                                           @Param("now") LocalDateTime now,
                                           @Param("sortColumn") String sortColumn,
                                           @Param("sortOrder") String sortOrder,
                                           @Param("offset") int offset,
                                           @Param("pageSize") int pageSize);

    int markAssetLoanLost(@Param("id") Long id, @Param("version") Integer version,
                          @Param("actorId") Long actorId, @Param("now") LocalDateTime now);

    AssetMaintenanceRecord selectAssetMaintenanceById(@Param("id") Long id);

    AssetMaintenanceRecord selectAssetMaintenanceForUpdate(@Param("id") Long id);

    int startAssetMaintenance(@Param("id") Long id, @Param("version") Integer version,
                              @Param("assignedToUserId") Long assignedToUserId,
                              @Param("assignedToName") String assignedToName,
                              @Param("startedBy") Long startedBy,
                              @Param("startedAt") LocalDateTime startedAt,
                              @Param("actorId") Long actorId, @Param("now") LocalDateTime now);

    int completeAssetMaintenance(@Param("id") Long id, @Param("version") Integer version,
                                 @Param("cost") BigDecimal cost, @Param("result") String result,
                                 @Param("disposition") String disposition,
                                 @Param("resultNote") String resultNote,
                                 @Param("completedBy") Long completedBy,
                                 @Param("completedAt") LocalDateTime completedAt,
                                 @Param("actorId") Long actorId, @Param("now") LocalDateTime now);

    int cancelAssetMaintenance(@Param("id") Long id, @Param("version") Integer version,
                               @Param("cancelReason") String cancelReason,
                               @Param("actorId") Long actorId, @Param("now") LocalDateTime now);

    int insertAssetMaintenanceMedia(@Param("maintenanceId") Long maintenanceId,
                                    @Param("mediaId") Long mediaId);

    List<Long> selectMaintenanceMediaIds(@Param("maintenanceId") Long maintenanceId);

    long countAssetMaintenances(@Param("userId") Long userId, @Param("viewAll") boolean viewAll,
                                @Param("status") String status, @Param("assetId") Long assetId,
                                @Param("type") String type, @Param("keyword") String keyword);

    List<AssetMaintenanceRecord> selectAssetMaintenances(
            @Param("userId") Long userId, @Param("viewAll") boolean viewAll,
            @Param("status") String status, @Param("assetId") Long assetId,
            @Param("type") String type, @Param("keyword") String keyword,
            @Param("sortColumn") String sortColumn, @Param("sortOrder") String sortOrder,
            @Param("offset") int offset, @Param("pageSize") int pageSize);
}
