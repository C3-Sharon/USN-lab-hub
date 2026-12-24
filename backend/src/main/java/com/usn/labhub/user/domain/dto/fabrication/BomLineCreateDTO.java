package com.usn.labhub.user.domain.dto.fabrication;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.databind.JsonMappingException;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

@Data
public class BomLineCreateDTO {

    @NotNull
    private Long componentId;

    @NotNull
    private BigDecimal quantity;

    @NotBlank
    @Size(max = 20)
    private String unit;

    @Size(max = 255)
    private String designators;

    @Size(max = 500)
    private String note;

    @JsonAnySetter
    public void rejectUnknown(String name, Object value) throws JsonMappingException {
        throw new JsonMappingException(null, "Unknown property: " + name);
    }
}
