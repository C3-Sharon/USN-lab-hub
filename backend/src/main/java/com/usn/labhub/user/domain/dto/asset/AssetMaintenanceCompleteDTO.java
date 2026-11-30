package com.usn.labhub.user.domain.dto.asset;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

@Data
public class AssetMaintenanceCompleteDTO {
    @NotNull
    private Integer version;

    @NotNull
    private Integer assetVersion;

    @DecimalMin("0.00")
    private BigDecimal cost;

    @NotNull
    @Pattern(regexp = "REPAIRED|MAINTAINED|PASSED|UNREPAIRABLE|NO_FAULT")
    private String result;

    @NotNull
    @Pattern(regexp = "IN_STOCK|RETIRED")
    private String disposition;

    @NotBlank
    @Size(min = 2, max = 2000)
    private String resultNote;

    @Size(max = 10)
    private List<Long> mediaIds;
}
