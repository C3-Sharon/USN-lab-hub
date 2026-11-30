package com.usn.labhub.user.domain.dto.asset;

import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class AssetLoanCreateDTO {
    @NotNull
    private Long assetId;

    @NotBlank
    @Size(min = 2, max = 500)
    private String purpose;

    @NotNull
    @Future
    private LocalDateTime dueAt;

    private Long projectId;

    private Long borrowerUserId;
}
