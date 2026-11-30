package com.usn.labhub.user.domain.dto.asset;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class AssetMarkLostDTO {
    @NotNull
    private Integer assetVersion;

    @NotBlank
    @Size(min = 2, max = 500)
    private String reason;

    private Long loanId;

    private Integer loanVersion;
}
