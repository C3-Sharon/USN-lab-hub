package com.usn.labhub.user.domain.dto.asset;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class AssetUpdateDTO {
    @NotBlank
    @Size(min = 2, max = 120)
    private String name;

    @NotNull
    private Long categoryId;

    @Size(min = 1, max = 120)
    private String model;

    @Size(min = 1, max = 120)
    private String serialNo;

    @NotBlank
    @Size(min = 1, max = 200)
    private String location;

    @NotNull
    private Long responsibleUserId;

    @NotNull
    @Pattern(regexp = "PURCHASE|DONATION|TRANSFER|SELF_BUILT|OTHER")
    private String purchaseSource;

    @Size(min = 1, max = 500)
    private String purchaseSourceNote;

    private Long purchaseRequestId;

    @PastOrPresent
    private LocalDate purchaseDate;

    @DecimalMin("0.00")
    private BigDecimal purchasePrice;

    private Long projectId;

    @Size(max = 2000)
    private String notes;

    @NotNull
    @Min(1)
    private Integer version;
}
