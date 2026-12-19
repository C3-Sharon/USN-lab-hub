package com.usn.labhub.user.domain.entity.inventory;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class StocktakeRecord {
    private Long id;
    private Long counterId;
    private Long reviewerId;
    private String status;
    private Long version;
    private String reviewNote;
    private LocalDateTime submittedAt;
    private LocalDateTime reviewedAt;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
