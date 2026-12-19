package com.usn.labhub.user.domain.vo.inventory;

import java.math.BigDecimal;

public record StocktakeLineVO(Long batchId, BigDecimal bookQuantity, BigDecimal actualQuantity,
                              BigDecimal deltaQuantity, String reason) {
}
