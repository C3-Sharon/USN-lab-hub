package com.usn.labhub.user.domain.dto.hardware;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class HardwareProductCreateDTO {

    @NotBlank
    private String code;

    @NotBlank
    @Size(max = 100)
    private String name;

    @NotBlank
    @Size(max = 40)
    private String category;

    @NotNull
    private Long ownerId;

    @Size(max = 80)
    private String teamName;

    @Size(max = 1000)
    private String summary;
}
