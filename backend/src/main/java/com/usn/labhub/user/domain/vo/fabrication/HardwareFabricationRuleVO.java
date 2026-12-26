package com.usn.labhub.user.domain.vo.fabrication;

import lombok.Data;

@Data
public class HardwareFabricationRuleVO {
    private Long id;
    private Long projectId;
    private Long hardwareVersionId;
    private String prefix;
    private Integer digits;
    private String mode;
    private Boolean locked;
    private Long version;
}
