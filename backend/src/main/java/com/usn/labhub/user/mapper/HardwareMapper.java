package com.usn.labhub.user.mapper;

import com.usn.labhub.user.domain.entity.hardware.HardwareProductRecord;
import com.usn.labhub.user.domain.entity.hardware.HardwareProjectContext;
import com.usn.labhub.user.domain.entity.hardware.HardwareProjectVersionRecord;
import com.usn.labhub.user.domain.entity.hardware.HardwareVersionRecord;
import com.usn.labhub.user.domain.entity.experiment.IdempotencyRow;
import com.usn.labhub.user.domain.vo.hardware.HardwareLinkVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface HardwareMapper {
    HardwareProjectContext selectProjectContext(@Param("projectId") Long projectId,
                                                @Param("userId") Long userId);

    boolean isProjectMember(@Param("projectId") Long projectId,
                            @Param("userId") Long userId);

    int insertProduct(HardwareProductRecord product);

    HardwareProductRecord selectProductById(@Param("id") Long id);

    HardwareProductRecord selectProductForUpdate(@Param("id") Long id);

    List<HardwareProductRecord> selectProductsByProject(@Param("projectId") Long projectId);

    int updateProductFields(@Param("id") Long id,
                            @Param("version") Long version,
                            @Param("name") String name,
                            @Param("category") String category,
                            @Param("ownerId") Long ownerId,
                            @Param("teamName") String teamName,
                            @Param("summary") String summary,
                            @Param("actorId") Long actorId,
                            @Param("now") LocalDateTime now);

    int updateProductStatus(@Param("id") Long id,
                            @Param("version") Long version,
                            @Param("fromStatus") String fromStatus,
                            @Param("toStatus") String toStatus,
                            @Param("actorId") Long actorId,
                            @Param("now") LocalDateTime now);

    int insertVersion(HardwareVersionRecord version);

    HardwareVersionRecord selectVersionById(@Param("id") Long id);

    HardwareVersionRecord selectVersionForUpdate(@Param("id") Long id);

    List<HardwareVersionRecord> selectVersionsByProduct(@Param("productId") Long productId);

    int updateVersionStatus(@Param("id") Long id,
                            @Param("version") Long version,
                            @Param("fromStatus") String fromStatus,
                            @Param("toStatus") String toStatus,
                            @Param("actorId") Long actorId,
                            @Param("now") LocalDateTime now);

    int touchVersion(@Param("id") Long id,
                     @Param("version") Long version,
                     @Param("actorId") Long actorId,
                     @Param("now") LocalDateTime now);

    int insertLink(HardwareProjectVersionRecord link);

    List<HardwareLinkVO> selectLinksByProject(@Param("projectId") Long projectId);

    int claimIdempotency(@Param("actorId") Long actorId, @Param("operation") String operation,
                         @Param("key") String key, @Param("digest") String digest,
                         @Param("now") LocalDateTime now);

    IdempotencyRow selectIdempotency(@Param("actorId") Long actorId,
                                     @Param("operation") String operation, @Param("key") String key);

    int completeIdempotency(@Param("actorId") Long actorId, @Param("operation") String operation,
                            @Param("key") String key, @Param("responseJson") String responseJson,
                            @Param("now") LocalDateTime now);
}
