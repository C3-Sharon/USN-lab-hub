package com.usn.labhub.user.domain.vo.hardware;

import lombok.Data;

@Data
public class HardwareAttachmentVO {
    private Long mediaId;
    private String kind;
    private String fileName;
    private Long sizeBytes;
    private String sha256;
}
