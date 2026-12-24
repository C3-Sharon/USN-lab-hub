package com.usn.labhub.user.domain.vo.fabrication;

import lombok.Data;

import java.util.List;

@Data
public class FabricationBatchVO {
    private Long id;
    private Long projectId;
    private Long hardwareVersionId;
    private Long version;
    private String batchNo;
    private Integer quantity;
    private Integer start;
    private List<Integer> numbers;
    private Long orderId;
    private Long ruleId;
    private List<String> serials;
    private String status;
}
