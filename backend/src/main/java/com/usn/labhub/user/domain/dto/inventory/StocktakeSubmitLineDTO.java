package com.usn.labhub.user.domain.dto.inventory;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.databind.JsonMappingException;
import java.math.BigDecimal;

public record StocktakeSubmitLineDTO(Long batchId, BigDecimal actualQuantity, String reason) {

    @JsonAnySetter
    public void rejectUnknown(String name, Object value) throws JsonMappingException {
        throw new JsonMappingException(null, "Unknown property: " + name);
    }
}
