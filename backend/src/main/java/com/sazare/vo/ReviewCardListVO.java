package com.sazare.vo;

import com.sazare.common.ReviewFocusType;

import java.time.LocalDateTime;

public record ReviewCardListVO(
        Long id,
        Long userErrorTypeId,
        ReviewFocusType focusType,
        Long errorTypeId,
        String errorTypeCode,
        String errorTypeName,
        String userErrorTypeName,
        String userErrorTypeDescription,
        String status,
        LocalDateTime dueAt,
        ReviewCycleProgressVO progress,
        LocalDateTime lastReviewedAt,
        LocalDateTime masteredAt
) {
}
