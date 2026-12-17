package com.usn.labhub.user.mapper;

import com.usn.labhub.user.domain.entity.hardware.HardwareProductRecord;
import com.usn.labhub.user.domain.entity.hardware.HardwareVersionRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

@Mapper
public interface HardwareMapper {
    int insertProduct(HardwareProductRecord product);

    HardwareProductRecord selectProductById(@Param("id") Long id);

    HardwareProductRecord selectProductForUpdate(@Param("id") Long id);

    int updateProductStatus(@Param("id") Long id,
                            @Param("version") Long version,
                            @Param("fromStatus") String fromStatus,
                            @Param("toStatus") String toStatus,
                            @Param("actorId") Long actorId,
                            @Param("now") LocalDateTime now);

    int insertVersion(HardwareVersionRecord version);

    HardwareVersionRecord selectVersionById(@Param("id") Long id);

    HardwareVersionRecord selectVersionForUpdate(@Param("id") Long id);

    int updateVersionStatus(@Param("id") Long id,
                            @Param("version") Long version,
                            @Param("fromStatus") String fromStatus,
                            @Param("toStatus") String toStatus,
                            @Param("actorId") Long actorId,
                            @Param("now") LocalDateTime now);
}
