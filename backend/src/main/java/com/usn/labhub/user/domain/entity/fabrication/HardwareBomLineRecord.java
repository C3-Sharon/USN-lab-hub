package com.usn.labhub.user.domain.entity.fabrication;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class HardwareBomLineRecord {
    private Long id;
    private Long bomId;
    private Long componentId;
    private BigDecimal quantity;
    private String unit;
    private String designators;
    private String note;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
