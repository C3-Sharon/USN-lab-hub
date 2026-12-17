package com.usn.labhub.user.domain.dto.hardware;

import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class HardwareProductUpdateDTO {

    @Size(max = 100)
    private String name;

    @Size(max = 40)
    private String category;

    private Long ownerId;

    @Size(max = 80)
    private String teamName;

    @Size(max = 1000)
    private String summary;
}
