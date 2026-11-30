package com.usn.labhub.user.domain.dto.asset;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class AssetMaintenanceCreateDTO {
    @NotNull
    private Long assetId;

    @NotNull
    @Pattern(regexp = "REPAIR|MAINTENANCE|INSPECTION")
    private String type;

    @NotBlank
    @Size(min = 2, max = 2000)
    private String problemDescription;

    @Size(max = 10)
    private List<Long> mediaIds;

    @NotNull
    private Integer assetVersion;
}
