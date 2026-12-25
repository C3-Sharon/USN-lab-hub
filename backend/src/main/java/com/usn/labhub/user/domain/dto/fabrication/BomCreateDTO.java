package com.usn.labhub.user.domain.dto.fabrication;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.databind.JsonMappingException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class BomCreateDTO {

    @NotBlank
    @Size(max = 40)
    private String bomVersion;

    @NotEmpty
    @Size(max = 500)
    @Valid
    private List<BomLineCreateDTO> lines;

    @JsonAnySetter
    public void rejectUnknown(String name, Object value) throws JsonMappingException {
        throw new JsonMappingException(null, "Unknown property: " + name);
    }
}
