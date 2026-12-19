package com.usn.labhub.user.domain.entity.inventory;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class StocktakeLineRecord {
    private Long id;
    private Long stocktakeId;
    private Long batchId;
    private BigDecimal bookQuantity;
    private BigDecimal actualQuantity;
    private BigDecimal deltaQuantity;
    private String reason;
    private Long bookMovementId;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
