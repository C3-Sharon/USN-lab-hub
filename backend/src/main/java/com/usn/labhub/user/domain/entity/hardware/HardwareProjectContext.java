package com.usn.labhub.user.domain.entity.hardware;

import lombok.Data;

@Data
public class HardwareProjectContext {
    private Long projectId;
    private String projectStatus;
    private String projectRole;
}
