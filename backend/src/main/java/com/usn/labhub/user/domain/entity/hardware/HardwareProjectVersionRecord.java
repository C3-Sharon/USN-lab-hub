package com.usn.labhub.user.domain.entity.hardware;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class HardwareProjectVersionRecord {
    private Long id;
    private Long projectId;
    private Long hardwareVersionId;
    private Long createdBy;
    private LocalDateTime createTime;
}
