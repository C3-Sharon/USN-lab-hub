package com.usn.labhub.user.domain.vo.fabrication;

import lombok.Data;

import java.util.List;

@Data
public class FabricationOrderVO {
    private Long id;
    private Long projectId;
    private Long hardwareVersionId;
    private Long bomId;
    private String orderNo;
    private String fabricatedAt;
    private String supplier;
    private Integer quantity;
    private Integer producedQuantity;
    private String status;
    private Long version;
    private List<Long> attachmentIds = List.of();
}
