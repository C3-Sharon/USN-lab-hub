package com.usn.labhub.user.domain.entity.asset;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class AssetAuditRecord {
    private Long id;
    private Long assetId;
    private String eventType;
    private Long actorId;
    private String actorName;
    private LocalDateTime occurredAt;
    private String reason;
    private String beforeStatus;
    private String afterStatus;
    private Long projectId;
    private Long loanId;
    private Long maintenanceId;
    private String requestId;
    private String idempotencyKeyHash;
}
