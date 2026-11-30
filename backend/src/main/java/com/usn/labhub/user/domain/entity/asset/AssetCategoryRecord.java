package com.usn.labhub.user.domain.entity.asset;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class AssetCategoryRecord {
    private Long id;
    private String code;
    private String name;
    private Long parentId;
    private String status;
    private Integer sortOrder;
    private Integer version;
    private Long createdBy;
    private LocalDateTime createTime;
    private Long updatedBy;
    private LocalDateTime updateTime;
}
