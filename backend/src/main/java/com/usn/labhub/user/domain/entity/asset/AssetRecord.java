package com.usn.labhub.user.domain.entity.asset;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
public class AssetRecord {
    private Long id;
    private String assetNo;
    private String name;
    private Long categoryId;
    private String model;
    private String serialNo;
    private String normalizedSerialNo;
    private String location;
    private String status;
    private Long responsibleUserId;
    private String purchaseSource;
    private String purchaseSourceNote;
    private Long purchaseRequestId;
    private LocalDate purchaseDate;
    private BigDecimal purchasePrice;
    private Long projectId;
    private Long sourceInventoryBatchId;
    private Long sourceMovementId;
    private Long primaryMediaId;
    private String notes;
    private Integer version;
    private Long createdBy;
    private LocalDateTime createTime;
    private Long updatedBy;
    private LocalDateTime updateTime;
}
