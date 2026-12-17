package com.usn.labhub.user.domain.vo.hardware;

import lombok.Data;

import java.util.List;
import java.util.Map;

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
    private List<Map<String, Object>> images = List.of();
}
