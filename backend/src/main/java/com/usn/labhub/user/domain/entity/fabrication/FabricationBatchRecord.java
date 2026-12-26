package com.usn.labhub.user.domain.entity.fabrication;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class FabricationBatchRecord {
    private Long id;
    private Long projectId;
    private Long hardwareVersionId;
    private Long fabricationOrderId;
    private Long ruleId;
    private String batchNo;
    private String normalizedBatchNo;
    private Integer quantity;
    private Integer start;
    private String numbersJson;
    private String status;
    private Long version;
    private Long createdBy;
    private LocalDateTime createTime;
    private Long updatedBy;
    private LocalDateTime updateTime;
}
