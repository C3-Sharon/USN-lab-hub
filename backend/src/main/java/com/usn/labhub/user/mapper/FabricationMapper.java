package com.usn.labhub.user.mapper;

import com.usn.labhub.user.domain.entity.fabrication.FabricationBatchRecord;
import com.usn.labhub.user.domain.entity.fabrication.FabricationOrderRecord;
import com.usn.labhub.user.domain.entity.fabrication.FabricationSerialRecord;
import com.usn.labhub.user.domain.entity.fabrication.HardwareBomLineRecord;
import com.usn.labhub.user.domain.entity.fabrication.HardwareBomRecord;
import com.usn.labhub.user.domain.entity.fabrication.HardwareFabricationRuleRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface FabricationMapper {
    boolean isVersionLinkedToProject(@Param("projectId") Long projectId,
                                     @Param("hardwareVersionId") Long hardwareVersionId);

    String selectComponentBaseUnit(@Param("componentId") Long componentId);

    String selectComponentStatus(@Param("componentId") Long componentId);

    int insertBom(HardwareBomRecord bom);

    HardwareBomRecord selectBomById(@Param("id") Long id);

    HardwareBomRecord selectBomForUpdate(@Param("id") Long id);

    List<HardwareBomRecord> selectBomsByVersion(@Param("hardwareVersionId") Long hardwareVersionId);

    int updateBomStatus(@Param("id") Long id,
                        @Param("version") Long version,
                        @Param("fromStatus") String fromStatus,
                        @Param("toStatus") String toStatus,
                        @Param("actorId") Long actorId,
                        @Param("now") LocalDateTime now);

    int insertBomLine(HardwareBomLineRecord line);

    List<HardwareBomLineRecord> selectBomLinesByBom(@Param("bomId") Long bomId);

    int insertOrder(FabricationOrderRecord order);

    FabricationOrderRecord selectOrderById(@Param("id") Long id);

    FabricationOrderRecord selectOrderForUpdate(@Param("id") Long id);

    List<FabricationOrderRecord> selectOrdersByVersion(@Param("hardwareVersionId") Long hardwareVersionId);

    int updateOrderStatus(@Param("id") Long id,
                          @Param("version") Long version,
                          @Param("fromStatus") String fromStatus,
                          @Param("toStatus") String toStatus,
                          @Param("actorId") Long actorId,
                          @Param("now") LocalDateTime now);

    int updateOrderProduced(@Param("id") Long id,
                            @Param("version") Long version,
                            @Param("producedQuantity") Integer producedQuantity,
                            @Param("toStatus") String toStatus,
                            @Param("actorId") Long actorId,
                            @Param("now") LocalDateTime now);

    int insertRule(HardwareFabricationRuleRecord rule);

    HardwareFabricationRuleRecord selectRuleById(@Param("id") Long id);

    HardwareFabricationRuleRecord selectRuleByVersion(@Param("hardwareVersionId") Long hardwareVersionId);

    HardwareFabricationRuleRecord selectRuleByVersionForUpdate(@Param("hardwareVersionId") Long hardwareVersionId);

    int updateRule(@Param("id") Long id,
                   @Param("version") Long version,
                   @Param("prefix") String prefix,
                   @Param("digits") Integer digits,
                   @Param("mode") String mode,
                   @Param("actorId") Long actorId,
                   @Param("now") LocalDateTime now);

    int lockRule(@Param("id") Long id,
                 @Param("version") Long version,
                 @Param("actorId") Long actorId,
                 @Param("now") LocalDateTime now);

    int insertBatch(FabricationBatchRecord batch);

    FabricationBatchRecord selectBatchById(@Param("id") Long id);

    List<FabricationBatchRecord> selectBatchesByOrder(@Param("fabricationOrderId") Long fabricationOrderId);

    int insertSerial(FabricationSerialRecord serial);

    List<FabricationSerialRecord> selectSerialsByBatch(@Param("batchId") Long batchId);
}
