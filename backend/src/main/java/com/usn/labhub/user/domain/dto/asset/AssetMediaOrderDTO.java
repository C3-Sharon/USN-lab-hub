package com.usn.labhub.user.domain.dto.asset;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record AssetMediaOrderDTO(
        @NotNull @Min(1) Integer assetVersion,
        @NotEmpty @Size(max = 5) List<@Valid AssetMediaOrderItemDTO> items) {
}
