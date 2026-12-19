package com.usn.labhub.user.domain.vo.inventory;

import java.time.LocalDateTime;

public record StocktakeHeaderVO(Long id, String status, Long version, Long counterId,
                                Long reviewerId, String reviewNote, LocalDateTime submittedAt,
                                LocalDateTime reviewedAt, LocalDateTime createTime) {
}
