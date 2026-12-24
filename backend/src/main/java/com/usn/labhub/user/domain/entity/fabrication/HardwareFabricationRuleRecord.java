package com.usn.labhub.user.domain.entity.fabrication;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class HardwareFabricationRuleRecord {
    private Long id;
    private Long hardwareVersionId;
    private String prefix;
    private Integer digits;
    private String mode;
    private Boolean locked;
    private Long version;
    private Long createdBy;
    private LocalDateTime createTime;
    private Long updatedBy;
    private LocalDateTime updateTime;
}
