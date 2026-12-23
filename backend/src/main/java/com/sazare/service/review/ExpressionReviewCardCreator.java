package com.sazare.service.review;

import com.sazare.entity.ReviewCard;
import com.sazare.entity.ReviewCycle;
import com.sazare.entity.ReviewCycleQuestion;
import com.sazare.exception.BusinessException;
import com.sazare.exception.ErrorCode;
import com.sazare.mapper.ReviewCardMapper;
import com.sazare.mapper.ReviewCycleMapper;
import com.sazare.mapper.ReviewCycleQuestionMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 创建表达卡片。用户主动想掌握一种说法，并不是答错了，因此不写入失败记录，
 * 卡片以“未复习”状态开始，首次正式复习时才产生 FSRS 记忆状态。调用方负责提供事务。
 */
@Service
public class ExpressionReviewCardCreator {

    private static final int FIRST_CYCLE_NO = 1;
    private static final String CYCLE_IN_PROGRESS = "IN_PROGRESS";
    private static final String QUESTION_ORIGINAL = "ORIGINAL";
    private static final String STATUS_PENDING = "PENDING";

    private final ReviewCardMapper reviewCardMapper;
    private final ReviewCycleMapper reviewCycleMapper;
    private final ReviewCycleQuestionMapper reviewCycleQuestionMapper;

    public ExpressionReviewCardCreator(
            ReviewCardMapper reviewCardMapper,
            ReviewCycleMapper reviewCycleMapper,
            ReviewCycleQuestionMapper reviewCycleQuestionMapper
    ) {
        this.reviewCardMapper = reviewCardMapper;
        this.reviewCycleMapper = reviewCycleMapper;
        this.reviewCycleQuestionMapper = reviewCycleQuestionMapper;
    }

    public ReviewCard create(Long userId, Long questionId, Long userErrorTypeId, LocalDateTime now) {
        ReviewCard card = ReviewPracticeErrorRecorder.newReviewCard(userId, userErrorTypeId, now);
        if (reviewCardMapper.insertCardIfAbsent(card) != 1) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "复习卡片已存在");
        }

        ReviewCycle cycle = new ReviewCycle();
        cycle.setReviewCardId(card.getId());
        cycle.setCycleNo(FIRST_CYCLE_NO);
        cycle.setStatus(CYCLE_IN_PROGRESS);
        cycle.setTargetSuccessCount(ReviewTargetPolicy.EXPRESSION_BASE_TARGET);
        cycle.setSuccessfulReviewCount(0);
        cycle.setFailedReviewCount(0);
        cycle.setVerificationRequiredAfter(now);
        cycle.setStartedAt(now);
        cycle.setCreatedAt(now);
        cycle.setUpdatedAt(now);
        reviewCycleMapper.insertCycle(cycle);

        ReviewCycleQuestion question = new ReviewCycleQuestion();
        question.setReviewCycleId(cycle.getId());
        question.setQuestionId(questionId);
        question.setQuestionRole(QUESTION_ORIGINAL);
        question.setReviewStatus(STATUS_PENDING);
        question.setAttemptCount(0);
        question.setSortOrder(0);
        question.setCreatedAt(now);
        question.setUpdatedAt(now);
        reviewCycleQuestionMapper.insertQuestion(question);
        return card;
    }
}
