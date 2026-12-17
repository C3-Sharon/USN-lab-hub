package com.usn.labhub.user.domain.vo.hardware;

import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
public class HardwareLinkVO {
    private Long id;
    private Long projectId;
    private Long hardwareVersionId;
    private String versionNo;
    private String codename;
    private String status;
    private Long version;
    private List<Map<String, Object>> attachments = List.of();
}
