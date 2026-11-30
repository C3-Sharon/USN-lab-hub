package com.usn.labhub.user.domain.dto.asset;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class AssetLoanHandoverDTO {
    @NotNull
    private Integer loanVersion;

    @NotNull
    private Integer assetVersion;

    @NotBlank
    @Size(min = 1, max = 1000)
    private String condition;

    @Size(max = 5)
    private List<Long> mediaIds;
}
