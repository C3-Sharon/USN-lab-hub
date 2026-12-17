package com.usn.labhub.user.domain.vo.hardware;

import lombok.Data;

import java.util.List;

@Data
public class HardwareLinkVO {
    private Long id;
    private Long projectId;
    private Long hardwareVersionId;
    private String versionNo;
    private String codename;
    private String status;
    private Long version;
    private List<HardwareAttachmentVO> attachments = List.of();
}
