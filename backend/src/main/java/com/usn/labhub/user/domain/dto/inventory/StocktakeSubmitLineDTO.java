package com.usn.labhub.user.domain.dto.inventory;

import java.math.BigDecimal;

public record StocktakeSubmitLineDTO(Long batchId, BigDecimal actualQuantity, String reason) {
}
