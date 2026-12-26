package com.usn.labhub.user.domain.dto.fabrication;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.databind.JsonMappingException;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class FabricationBatchCreateDTO {

    @NotBlank
    @Size(max = 40)
    private String batchNo;

    @NotNull
    @Min(1)
    @Max(10000)
    private Integer quantity;

    private Integer start;

    private List<Integer> numbers;

    @NotNull
    @Min(0)
    private Long ruleVersion;

    @JsonAnySetter
    public void rejectUnknown(String name, Object value) throws JsonMappingException {
        throw new JsonMappingException(null, "Unknown property: " + name);
    }
}
