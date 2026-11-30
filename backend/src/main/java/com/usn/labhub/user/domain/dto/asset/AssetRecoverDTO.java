package com.usn.labhub.user.domain.dto.asset;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class AssetRecoverDTO {
    @NotNull
    private Integer assetVersion;

    @NotNull
    @Pattern(regexp = "IN_STOCK|MAINTENANCE")
    private String disposition;

    @NotBlank
    @Size(min = 2, max = 500)
    private String reason;

    @NotBlank
    @Size(min = 1, max = 200)
    private String location;

    @NotBlank
    @Size(min = 2, max = 2000)
    private String inspectionNote;
}
