package com.usn.labhub.user.domain.dto.asset;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class AssetLoanConfirmReturnDTO {
    @NotNull
    private Integer loanVersion;

    @NotNull
    private Integer assetVersion;

    @NotNull
    @Pattern(regexp = "NORMAL|DAMAGED|MISSING_PARTS")
    private String acceptedCondition;

    @Size(min = 1, max = 1000)
    private String acceptedNote;

    @Size(max = 5)
    private List<Long> mediaIds;
}
