package com.usn.labhub.user.domain.entity.fabrication;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class HardwareBomRecord {
    private Long id;
    private Long hardwareVersionId;
    private String bomVersion;
    private String normalizedBomVersion;
    private String status;
    private Long version;
    private Long createdBy;
    private LocalDateTime createTime;
    private Long updatedBy;
    private LocalDateTime updateTime;
}
