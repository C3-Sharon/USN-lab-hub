package com.usn.labhub.user.domain.entity.fabrication;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class FabricationSerialRecord {
    private Long id;
    private Long batchId;
    private Long hardwareVersionId;
    private String serial;
    private Integer serialNumber;
    private Long createdBy;
    private LocalDateTime createTime;
}
