package com.usn.labhub.user.domain.vo.asset;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Data
public class AssetMaintenanceVO {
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
    private List<Long> mediaIds;
    private String cancelReason;
    private Long sourceLoanId;
    private Integer version;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
