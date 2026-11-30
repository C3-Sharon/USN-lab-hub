package com.usn.labhub.user.domain.vo.asset;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class AssetCategoryVO {
    private Long id;
    private String code;
    private String name;
    private Long parentId;
    private String status;
    private Integer sortOrder;
    private Integer version;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private List<AssetCategoryVO> children = new ArrayList<>();
}
