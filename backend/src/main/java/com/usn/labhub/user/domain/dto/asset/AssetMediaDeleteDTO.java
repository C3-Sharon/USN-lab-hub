package com.usn.labhub.user.domain.dto.asset;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record AssetMediaDeleteDTO(
        @NotNull @Min(1) Integer assetVersion,
        @NotNull @Min(1) Integer mediaVersion,
        @NotBlank @Size(max = 500) String reason) {
}
