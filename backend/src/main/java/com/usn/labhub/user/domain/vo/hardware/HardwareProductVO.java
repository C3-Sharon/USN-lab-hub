package com.usn.labhub.user.domain.vo.hardware;

import com.usn.labhub.user.domain.vo.component.MediaObjectVO;
import lombok.Data;

import java.util.List;

@Data
public class HardwareProductVO {
    private Long id;
    private Long projectId;
    private String code;
    private String name;
    private String category;
    private Long ownerId;
    private String teamName;
    private String summary;
    private String status;
    private Long version;
    private List<MediaObjectVO> images = List.of();
}
