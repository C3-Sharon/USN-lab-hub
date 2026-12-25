package com.usn.labhub.user.domain.vo.fabrication;

import lombok.Data;

import java.math.BigDecimal;

@Data
public class HardwareBomLineVO {
    private Long componentId;
    private BigDecimal quantity;
    private String unit;
    private String designators;
    private String note;
}
