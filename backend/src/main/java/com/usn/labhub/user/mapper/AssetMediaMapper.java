package com.usn.labhub.user.mapper;

import com.usn.labhub.user.domain.entity.component.MediaObjectRecord;
import com.usn.labhub.user.domain.vo.component.MediaObjectVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface AssetMediaMapper {
    List<MediaObjectVO> selectReadyByAsset(@Param("assetId") Long assetId);

    MediaObjectRecord selectReadyMedia(@Param("mediaId") Long mediaId);

    MediaObjectVO selectReadyMediaView(@Param("mediaId") Long mediaId);

    MediaObjectRecord selectReadyMediaForUpdate(@Param("mediaId") Long mediaId);

    MediaObjectRecord selectReadyBySha(@Param("assetId") Long assetId,
                                       @Param("sha256") String sha256,
                                       @Param("excludeMediaId") Long excludeMediaId);

    long countReadyByAsset(@Param("assetId") Long assetId);

    int insertMedia(MediaObjectRecord media);

    int markDeleted(@Param("mediaId") Long mediaId, @Param("version") Integer version,
                    @Param("deletedBy") Long deletedBy, @Param("deletedAt") LocalDateTime deletedAt);

    int updateAssetMediaState(@Param("assetId") Long assetId,
                              @Param("assetVersion") Integer assetVersion,
                              @Param("primaryMediaId") Long primaryMediaId,
                              @Param("updatedBy") Long updatedBy,
                              @Param("updatedAt") LocalDateTime updatedAt);

    List<MediaObjectRecord> selectReadyRecordsForUpdate(@Param("assetId") Long assetId);

    MediaObjectRecord selectPrimaryForUpdate(@Param("assetId") Long assetId);

    MediaObjectRecord selectFirstReadyForUpdate(@Param("assetId") Long assetId);

    int updateMediaRole(@Param("mediaId") Long mediaId, @Param("version") Integer version,
                        @Param("role") String role, @Param("primarySlot") Integer primarySlot);

    int updateMediaSortOrder(@Param("mediaId") Long mediaId, @Param("version") Integer version,
                             @Param("sortOrder") Integer sortOrder);

    long countLoanMediaRefs(@Param("mediaId") Long mediaId);

    long countMaintenanceMediaRefs(@Param("mediaId") Long mediaId);
}
