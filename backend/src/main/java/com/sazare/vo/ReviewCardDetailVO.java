package com.sazare.vo;

import com.sazare.common.ReviewFocusType;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record ReviewCardDetailVO(
        Long id,
        Long userErrorTypeId,
        ReviewFocusType focusType,
        String userErrorTypeName,
        String userErrorTypeDescription,
        String originalExpression,
        Long errorTypeId,
        String errorTypeCode,
        String errorTypeName,
        String status,
        BigDecimal easeFactor,
        Integer repetitionCount,
        Integer intervalDays,
        Integer lapseCount,
        LocalDateTime dueAt,
        LocalDateTime lastReviewedAt,
        LocalDateTime masteredAt,
        String reviewState,
        ReviewCycleProgressVO progress,
        ReviewQuestionVO currentQuestion,
        List<ReviewAttemptHistoryVO> reviewAttempts,
        String schedulingAlgorithm,
        Double fsrsStability,
        Double fsrsDifficulty,
        Double desiredRetention
) {
}
