package com.usn.labhub.user.domain.dto.asset;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class AssetMaintenanceStartDTO {
    @NotNull
    private Integer version;

    @NotNull
    private Integer assetVersion;

    @NotNull
    private Long assignedToUserId;
}
