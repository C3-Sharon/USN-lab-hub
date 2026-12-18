package com.usn.labhub.user.domain.entity.hardware;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class HardwareVersionRecord {
    private Long id;
    private Long productId;
    private String versionNo;
    private String normalizedVersionNo;
    private String codename;
    private String status;
    private Long version;
    private Long createdBy;
    private LocalDateTime createTime;
    private Long updatedBy;
    private LocalDateTime updateTime;
}
