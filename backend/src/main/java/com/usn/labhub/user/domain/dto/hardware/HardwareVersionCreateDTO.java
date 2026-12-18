package com.usn.labhub.user.domain.dto.hardware;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class HardwareVersionCreateDTO {

    @NotBlank
    private String versionNo;

    @Size(max = 80)
    private String codename;
}
