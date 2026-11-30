package com.usn.labhub.user.domain.dto.asset;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class AssetCategoryUpdateDTO {
    @NotBlank
    @Size(min = 2, max = 60)
    private String name;

    @Min(0)
    @Max(9999)
    private Integer sortOrder;

    @NotNull
    @Min(1)
    private Integer version;
}
