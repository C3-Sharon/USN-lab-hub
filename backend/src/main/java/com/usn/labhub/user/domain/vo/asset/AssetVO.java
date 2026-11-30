package com.usn.labhub.user.domain.vo.asset;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class AssetVO {
    private Long id;
    private String assetNo;
    private String name;
    private Long categoryId;
    private String categoryName;
    private String categoryCode;
    private String model;
    private String serialNo;
    private String location;
    private String status;
    private String availability;
    private Long responsibleUserId;
    private String responsibleUserName;
    private String purchaseSource;
    private String purchaseSourceNote;
    private Long purchaseRequestId;
    private LocalDate purchaseDate;
    private BigDecimal purchasePrice;
    private Long projectId;
    private String projectName;
    private Long sourceInventoryBatchId;
    private Long sourceMovementId;
    private List<Long> mediaIds = new ArrayList<>();
    private Long primaryMediaId;
    private String imageState;
    private String placeholderKey;
    private String notes;
    private Integer version;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
