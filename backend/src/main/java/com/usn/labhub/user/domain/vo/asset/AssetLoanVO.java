package com.usn.labhub.user.domain.vo.asset;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class AssetLoanVO {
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
    private Boolean overdue;
    private Long overdueDurationMinutes;
    private String handoverCondition;
    private List<Long> handoverMediaIds;
    private Long handedOverBy;
    private LocalDateTime handedOverAt;
    private String returnReportCondition;
    private String returnNote;
    private List<Long> returnMediaIds;
    private LocalDateTime returnRequestedAt;
    private String acceptedCondition;
    private String acceptedNote;
    private Long acceptedBy;
    private LocalDateTime acceptedAt;
    private String cancelReason;
    private Long canceledBy;
    private LocalDateTime canceledAt;
    private Integer version;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
