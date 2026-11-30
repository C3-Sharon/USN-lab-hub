package com.usn.labhub.user.domain.dto.asset;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record AssetMediaVersionDTO(
        @NotNull @Min(1) Integer assetVersion,
        @NotNull @Min(1) Integer mediaVersion) {
}
