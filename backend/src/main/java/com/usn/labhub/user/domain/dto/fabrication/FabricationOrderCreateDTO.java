package com.usn.labhub.user.domain.dto.fabrication;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.databind.JsonMappingException;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class FabricationOrderCreateDTO {

    @NotBlank
    @Size(max = 40)
    private String orderNo;

    @NotNull
    private Long bomId;

    @NotBlank
    private String fabricatedAt;

    @NotBlank
    @Size(max = 100)
    private String supplier;

    @NotNull
    private Integer quantity;

    private List<Long> attachmentIds;

    @JsonAnySetter
    public void rejectUnknown(String name, Object value) throws JsonMappingException {
        throw new JsonMappingException(null, "Unknown property: " + name);
    }
}
