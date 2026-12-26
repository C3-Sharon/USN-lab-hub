package com.usn.labhub.user.domain.dto.fabrication;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.databind.JsonMappingException;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class FabricationRuleUpsertDTO {

    @NotBlank
    @Size(max = 16)
    private String prefix;

    @NotNull
    @Min(1)
    @Max(9)
    private Integer digits;

    @NotBlank
    private String mode;

    @JsonAnySetter
    public void rejectUnknown(String name, Object value) throws JsonMappingException {
        throw new JsonMappingException(null, "Unknown property: " + name);
    }
}
