package com.usn.labhub.user.domain.entity.asset;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class AssetMaintenanceRecord {
    private Long id;
    private String maintenanceNo;
    private Long assetId;
    private String assetNo;
    private String assetName;
    private String type;
    private String status;
    private Long reportedBy;
    private LocalDateTime reportedAt;
    private Long assignedToUserId;
    private String assignedToName;
    private String problemDescription;
    private Long startedBy;
    private LocalDateTime startedAt;
    private Long completedBy;
    private LocalDateTime completedAt;
    private BigDecimal cost;
    private String result;
    private String completionDisposition;
    private String resultNote;
    private String cancelReason;
    private Long sourceLoanId;
    private Integer version;
    private Long createdBy;
    private LocalDateTime createTime;
    private Long updatedBy;
    private LocalDateTime updateTime;
}
