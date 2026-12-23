package com.usn.labhub.user.domain.dto.inventory;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.databind.JsonMappingException;
import java.util.List;

public record StocktakeCreateDTO(List<StocktakeLineCreateDTO> lines) {

    @JsonAnySetter
    public void rejectUnknown(String name, Object value) throws JsonMappingException {
        throw new JsonMappingException(null, "Unknown property: " + name);
    }
}
