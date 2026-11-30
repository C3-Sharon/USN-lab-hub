package com.usn.labhub.user.domain.entity.asset;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class AssetConversionCommandRecord {
    private Long id;
    private String commandNo;
    private Long componentId;
    private Long batchId;
    private BigDecimal quantity;
    private String unit;
    private String reason;
    private Long operatorId;
    private LocalDateTime occurredAt;
    private Long movementId;
    private String requestId;
    private Long createdBy;
    private LocalDateTime createTime;
}
