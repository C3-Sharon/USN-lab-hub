package com.usn.labhub.user.domain.dto.hardware;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class HardwareLinkCreateDTO {

    @NotNull
    private Long hardwareVersionId;
}
