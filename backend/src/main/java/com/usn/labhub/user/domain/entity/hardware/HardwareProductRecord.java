package com.usn.labhub.user.domain.entity.hardware;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class HardwareProductRecord {
    private Long id;
    private Long projectId;
    private String code;
    private String normalizedCode;
    private String name;
    private String category;
    private Long ownerId;
    private String teamName;
    private String summary;
    private String status;
    private Long version;
    private Long createdBy;
    private LocalDateTime createTime;
    private Long updatedBy;
    private LocalDateTime updateTime;
}
