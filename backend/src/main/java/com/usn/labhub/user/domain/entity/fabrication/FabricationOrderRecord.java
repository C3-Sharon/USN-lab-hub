package com.usn.labhub.user.domain.entity.fabrication;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class FabricationOrderRecord {
    private Long id;
    private Long projectId;
    private Long hardwareVersionId;
    private Long bomId;
    private String orderNo;
    private String normalizedOrderNo;
    private LocalDateTime fabricatedAt;
    private String supplier;
    private Integer quantity;
    private Integer producedQuantity;
    private String attachmentIdsJson;
    private String status;
    private Long version;
    private Long createdBy;
    private LocalDateTime createTime;
    private Long updatedBy;
    private LocalDateTime updateTime;
}
