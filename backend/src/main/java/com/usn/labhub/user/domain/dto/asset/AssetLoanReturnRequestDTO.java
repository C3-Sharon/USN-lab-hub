package com.usn.labhub.user.domain.dto.asset;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class AssetLoanReturnRequestDTO {
    @NotNull
    private Integer loanVersion;

    @NotNull
    @Pattern(regexp = "NORMAL|DAMAGED|MISSING_PARTS")
    private String condition;

    @Size(min = 2, max = 1000)
    private String note;

    @Size(max = 5)
    private List<Long> mediaIds;
}
