package com.usn.labhub.user.domain.entity.asset;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class AssetLoanRecord {
    private Long id;
    private String loanNo;
    private Long assetId;
    private String assetNo;
    private String assetName;
    private Long borrowerUserId;
    private String borrowerName;
    private Long projectId;
    private String projectName;
    private String purpose;
    private LocalDateTime dueAt;
    private String status;
    private String handoverCondition;
    private Long handedOverBy;
    private LocalDateTime handedOverAt;
    private String returnReportCondition;
    private String returnNote;
    private LocalDateTime returnRequestedAt;
    private String acceptedCondition;
    private String acceptedNote;
    private Long acceptedBy;
    private LocalDateTime acceptedAt;
    private String cancelReason;
    private Long canceledBy;
    private LocalDateTime canceledAt;
    private Integer version;
    private Long createdBy;
    private LocalDateTime createTime;
    private Long updatedBy;
    private LocalDateTime updateTime;
}
