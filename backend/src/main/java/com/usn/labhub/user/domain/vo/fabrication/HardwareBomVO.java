package com.usn.labhub.user.domain.vo.fabrication;

import lombok.Data;

import java.util.List;

@Data
public class HardwareBomVO {
    private Long id;
    private Long projectId;
    private Long hardwareVersionId;
    private String bomVersion;
    private String status;
    private Long version;
    private List<HardwareBomLineVO> lines = List.of();
}
