package com.usn.labhub.user.mapper;

import com.usn.labhub.user.domain.entity.component.MediaObjectRecord;
import com.usn.labhub.user.domain.vo.component.MediaObjectVO;
import com.usn.labhub.user.domain.vo.hardware.HardwareAttachmentVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface HardwareMediaMapper {

    List<MediaObjectVO> selectReadyImages(@Param("productId") Long productId);

    long countReadyImages(@Param("productId") Long productId);

    MediaObjectRecord selectReadyImage(@Param("productId") Long productId,
                                       @Param("mediaId") Long mediaId);

    List<HardwareAttachmentVO> selectReadyAttachments(@Param("versionId") Long versionId);

    MediaObjectRecord selectReadyAttachment(@Param("versionId") Long versionId,
                                            @Param("mediaId") Long mediaId);

    MediaObjectRecord selectReadyMediaForUpdate(@Param("mediaId") Long mediaId);

    MediaObjectRecord selectFirstReadyImageForUpdate(@Param("productId") Long productId);

    int insertMedia(MediaObjectRecord media);

    int markDeleted(@Param("mediaId") Long mediaId,
                    @Param("version") Integer version,
                    @Param("deletedBy") Long deletedBy,
                    @Param("deletedAt") LocalDateTime deletedAt);

    int promotePrimary(@Param("mediaId") Long mediaId,
                       @Param("version") Integer version);
}
