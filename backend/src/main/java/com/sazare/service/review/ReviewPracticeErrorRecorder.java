package com.sazare.service.review;

import com.sazare.common.ReviewFocusType;
import com.sazare.entity.ReviewCard;
import com.sazare.entity.ReviewCycle;
import com.sazare.entity.ReviewCycleQuestion;
import com.sazare.entity.UserErrorType;
import com.sazare.exception.BusinessException;
import com.sazare.exception.ErrorCode;
import com.sazare.mapper.ReviewAttemptMapper;
import com.sazare.mapper.ReviewCardMapper;
import com.sazare.mapper.ReviewCycleMapper;
import com.sazare.mapper.ReviewCycleQuestionMapper;
import com.sazare.mapper.UserErrorTypeMapper;
import com.sazare.util.ReviewDueAtCalculator;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 把练习 / 纠错 / 对话导入中确认的错误记入复习卡片：按需建卡、开启新周期或追加到当前周期，
 * 并按一次失败作答推进 FSRS 调度。调用方负责提供事务。
 */
@Service
public class ReviewPracticeErrorRecorder {

    private static final String CARD_ACTIVE = "ACTIVE";
    private static final String CARD_MASTERED = "MASTERED";
    private static final String CYCLE_IN_PROGRESS = "IN_PROGRESS";
    private static final String QUESTION_ORIGINAL = "ORIGINAL";
    private static final String STATUS_RETRY = "RETRY";
    private static final String RESULT_FAIL = "FAIL";
    private static final String SOURCE_PRACTICE_ERROR = "PRACTICE_ERROR";
    private static final String SOURCE_CHAT_IMPORT = "CHAT_IMPORT";
    private static final String DEFAULT_SEVERITY = "MEDIUM";
    private static final String INITIAL_EASE_FACTOR = "2.5000";
    private static final int INITIAL_INTERVAL_DAYS = 1;
    private static final int FAILED_QUALITY = 2;

    private final ReviewCardMapper reviewCardMapper;
    private final ReviewCycleMapper reviewCycleMapper;
    private final ReviewCycleQuestionMapper reviewCycleQuestionMapper;
    private final ReviewAttemptMapper reviewAttemptMapper;
    private final UserErrorTypeMapper userErrorTypeMapper;
    private final ReviewEntityLoader entityLoader;
    private final ReviewCardScheduleService cardScheduleService;

    public ReviewPracticeErrorRecorder(
            ReviewCardMapper reviewCardMapper,
            ReviewCycleMapper reviewCycleMapper,
            ReviewCycleQuestionMapper reviewCycleQuestionMapper,
            ReviewAttemptMapper reviewAttemptMapper,
            UserErrorTypeMapper userErrorTypeMapper,
            ReviewEntityLoader entityLoader,
            ReviewCardScheduleService cardScheduleService
    ) {
        this.reviewCardMapper = reviewCardMapper;
        this.reviewCycleMapper = reviewCycleMapper;
        this.reviewCycleQuestionMapper = reviewCycleQuestionMapper;
        this.reviewAttemptMapper = reviewAttemptMapper;
        this.userErrorTypeMapper = userErrorTypeMapper;
        this.entityLoader = entityLoader;
        this.cardScheduleService = cardScheduleService;
    }

    public ReviewCard recordPracticeError(
            Long userId,
            Long userAnswerId,
            Long questionId,
            Long userErrorTypeId,
            LocalDateTime occurredAt
    ) {
        UserErrorType userErrorType = userErrorTypeMapper.selectActiveByIdAndUserId(userErrorTypeId, userId);
        if (userErrorType == null) {
            throw business("用户错误类型不存在或不属于当前用户");
        }
        requireErrorFocus(userErrorType);
        entityLoader.requireQuestion(questionId);

        ReviewCard card = reviewCardMapper.selectForUpdateByUserErrorTypeId(userErrorTypeId);
        boolean newCard = false;
        if (card == null) {
            ReviewCard candidate = newReviewCard(userId, userErrorTypeId, occurredAt);
            newCard = reviewCardMapper.insertCardIfAbsent(candidate) == 1;
            card = reviewCardMapper.selectForUpdateByUserErrorTypeId(userErrorTypeId);
        }
        if (card == null || !card.getUserId().equals(userId)) {
            throw business("复习卡片归属不合法");
        }
        if (reviewAttemptMapper.existsByCardIdAndUserAnswerId(card.getId(), userAnswerId)) {
            return card;
        }

        int targetSuccessCount = resolveTargetSuccessCount(card, userAnswerId);
        if (newCard) {
            createPracticeFailureCycle(card, userAnswerId, questionId, 1, 0, occurredAt,
                    SOURCE_PRACTICE_ERROR, targetSuccessCount);
            return card;
        }
        if (CARD_MASTERED.equals(card.getStatus())) {
            int cycleNo = reviewCycleMapper.selectMaxCycleNo(card.getId()) + 1;
            createPracticeFailureCycle(card, userAnswerId, questionId, cycleNo, 1, occurredAt,
                    SOURCE_PRACTICE_ERROR, targetSuccessCount);
            return card;
        }
        applyPracticeFailureToCurrentCycle(card, userAnswerId, questionId, occurredAt,
                SOURCE_PRACTICE_ERROR, targetSuccessCount);
        return card;
    }

    /**
     * 同一错误类型涉及多道题时只计一次失败，其余题目作为重试原题追加到当前周期。
     */
    public void recordPracticeErrors(
            Long userId,
            Long userAnswerId,
            List<Long> questionIds,
            Long userErrorTypeId,
            LocalDateTime occurredAt
    ) {
        List<Long> distinctQuestionIds = questionIds.stream().distinct().toList();
        if (distinctQuestionIds.isEmpty()) {
            return;
        }
        distinctQuestionIds.forEach(entityLoader::requireQuestion);
        ReviewCard card = recordPracticeError(
                userId,
                userAnswerId,
                distinctQuestionIds.getFirst(),
                userErrorTypeId,
                occurredAt
        );
        ReviewCycle cycle = entityLoader.requireCurrentCycleForUpdate(card.getId());
        int insertedCount = 0;
        for (Long questionId : distinctQuestionIds) {
            ReviewCycleQuestion cycleQuestion = newOriginalRetryQuestion(cycle.getId(), questionId, occurredAt);
            insertedCount += reviewCycleQuestionMapper.insertQuestionIfAbsent(cycleQuestion);
        }
        if (insertedCount == 0) {
            return;
        }
        reviewCycleMapper.updateProgress(
                cycle.getId(),
                resolveTargetSuccessCount(card, userAnswerId),
                cycle.getSuccessfulReviewCount(),
                cycle.getFailedReviewCount(),
                occurredAt,
                occurredAt
        );
    }

    public ReviewCard recordChatImportErrors(
            Long userId,
            List<Long> questionIds,
            Long userErrorTypeId,
            String severity,
            LocalDateTime now
    ) {
        UserErrorType type = userErrorTypeMapper.selectActiveByIdAndUserId(userErrorTypeId, userId);
        if (type == null) {
            throw business("用户错误类型不存在或不属于当前用户");
        }
        requireErrorFocus(type);
        List<Long> ids = questionIds.stream().distinct().toList();
        if (ids.isEmpty()) {
            throw business("导入复习题不能为空");
        }
        ids.forEach(entityLoader::requireQuestion);
        int target = ReviewTargetPolicy.baseTarget(severity);
        ReviewCard card = reviewCardMapper.selectForUpdateByUserErrorTypeId(userErrorTypeId);
        boolean newCard = false;
        if (card == null) {
            newCard = reviewCardMapper.insertCardIfAbsent(newReviewCard(userId, userErrorTypeId, now)) == 1;
            card = reviewCardMapper.selectForUpdateByUserErrorTypeId(userErrorTypeId);
        }
        if (card == null || !userId.equals(card.getUserId()) || Boolean.TRUE.equals(card.getDeleted())) {
            throw business("复习卡片不存在或已删除");
        }
        if (newCard) {
            createPracticeFailureCycle(card, null, ids.getFirst(), 1, 0, now, SOURCE_CHAT_IMPORT, target);
        } else if (CARD_MASTERED.equals(card.getStatus())) {
            createPracticeFailureCycle(card, null, ids.getFirst(),
                    reviewCycleMapper.selectMaxCycleNo(card.getId()) + 1, 1, now, SOURCE_CHAT_IMPORT, target);
        } else {
            applyPracticeFailureToCurrentCycle(card, null, ids.getFirst(), now, SOURCE_CHAT_IMPORT, target);
        }
        ReviewCycle cycle = entityLoader.requireCurrentCycleForUpdate(card.getId());
        for (Long id : ids) {
            reviewCycleQuestionMapper.insertQuestionIfAbsent(newOriginalRetryQuestion(cycle.getId(), id, now));
        }
        return card;
    }

    private void createPracticeFailureCycle(
            ReviewCard card,
            Long userAnswerId,
            Long questionId,
            int cycleNo,
            int initialFailureCount,
            LocalDateTime occurredAt,
            String source,
            int targetSuccessCount
    ) {
        ReviewCycle cycle = new ReviewCycle();
        cycle.setReviewCardId(card.getId());
        cycle.setCycleNo(cycleNo);
        cycle.setStatus(CYCLE_IN_PROGRESS);
        cycle.setTargetSuccessCount(targetSuccessCount);
        cycle.setSuccessfulReviewCount(0);
        cycle.setFailedReviewCount(initialFailureCount);
        cycle.setVerificationRequiredAfter(occurredAt);
        cycle.setStartedAt(occurredAt);
        cycle.setCompletedAt(null);
        cycle.setCreatedAt(occurredAt);
        cycle.setUpdatedAt(occurredAt);
        reviewCycleMapper.insertCycle(cycle);

        ReviewCycleQuestion cycleQuestion = newOriginalRetryQuestion(cycle.getId(), questionId, occurredAt);
        reviewCycleQuestionMapper.insertQuestion(cycleQuestion);
        applyPracticeFailureSchedule(card, cycle, cycleQuestion, userAnswerId, occurredAt, source);
    }

    private void applyPracticeFailureToCurrentCycle(
            ReviewCard card,
            Long userAnswerId,
            Long questionId,
            LocalDateTime occurredAt,
            String source,
            int targetSuccessCount
    ) {
        ReviewCycle cycle = entityLoader.requireCurrentCycleForUpdate(card.getId());
        ReviewCycleQuestion cycleQuestion = reviewCycleQuestionMapper
                .selectByCycleIdAndQuestionId(cycle.getId(), questionId);
        if (cycleQuestion == null) {
            cycleQuestion = newOriginalRetryQuestion(cycle.getId(), questionId, occurredAt);
            reviewCycleQuestionMapper.insertQuestionIfAbsent(cycleQuestion);
            cycleQuestion = reviewCycleQuestionMapper.selectByCycleIdAndQuestionId(cycle.getId(), questionId);
        } else {
            reviewCycleQuestionMapper.markPracticeFailure(
                    cycleQuestion.getId(), cycleQuestion.getAttemptCount() + 1, occurredAt);
            cycleQuestion.setAttemptCount(cycleQuestion.getAttemptCount() + 1);
        }
        int failedCount = cycle.getFailedReviewCount() + 1;
        reviewCycleMapper.updateProgress(
                cycle.getId(), targetSuccessCount, cycle.getSuccessfulReviewCount(), failedCount, occurredAt, occurredAt);
        cycle.setTargetSuccessCount(targetSuccessCount);
        cycle.setFailedReviewCount(failedCount);
        cycle.setVerificationRequiredAfter(occurredAt);
        applyPracticeFailureSchedule(card, cycle, cycleQuestion, userAnswerId, occurredAt, source);
    }

    private void applyPracticeFailureSchedule(
            ReviewCard card,
            ReviewCycle cycle,
            ReviewCycleQuestion cycleQuestion,
            Long userAnswerId,
            LocalDateTime occurredAt,
            String source
    ) {
        FsrsResult scheduled = cardScheduleService.schedule(card, FAILED_QUALITY, occurredAt);
        LocalDateTime dueAt = ReviewDueAtCalculator.calculate(occurredAt, scheduled.intervalDays());
        cardScheduleService.updateCard(card, scheduled, false, dueAt, occurredAt);
        cardScheduleService.insertAttempt(
                card.getUserId(), card.getId(), cycle.getId(), cycleQuestion.getId(), userAnswerId,
                source, RESULT_FAIL, FAILED_QUALITY, false, null, scheduled,
                cycle.getSuccessfulReviewCount(), dueAt, occurredAt);
    }

    private int resolveTargetSuccessCount(ReviewCard card, Long userAnswerId) {
        return reviewCardMapper.selectConfirmedSeverities(
                        card.getUserId(), userAnswerId, card.getUserErrorTypeId()).stream()
                .mapToInt(ReviewTargetPolicy::baseTarget)
                .max()
                .orElse(ReviewTargetPolicy.baseTarget(DEFAULT_SEVERITY));
    }

    static ReviewCard newReviewCard(Long userId, Long userErrorTypeId, LocalDateTime now) {
        ReviewCard card = new ReviewCard();
        card.setUserId(userId);
        card.setUserErrorTypeId(userErrorTypeId);
        card.setStatus(CARD_ACTIVE);
        card.setEaseFactor(new BigDecimal(INITIAL_EASE_FACTOR));
        card.setRepetitionCount(0);
        card.setIntervalDays(INITIAL_INTERVAL_DAYS);
        card.setLapseCount(0);
        card.setDueAt(ReviewDueAtCalculator.calculate(now, card.getIntervalDays()));
        card.setLastReviewedAt(null);
        card.setMasteredAt(null);
        card.setDeleted(false);
        card.setCreatedAt(now);
        card.setUpdatedAt(now);
        return card;
    }

    private ReviewCycleQuestion newOriginalRetryQuestion(Long cycleId, Long questionId, LocalDateTime now) {
        ReviewCycleQuestion question = new ReviewCycleQuestion();
        question.setReviewCycleId(cycleId);
        question.setQuestionId(questionId);
        question.setQuestionRole(QUESTION_ORIGINAL);
        question.setReviewStatus(STATUS_RETRY);
        question.setAttemptCount(1);
        question.setLastQuality(FAILED_QUALITY);
        question.setLastAttemptAt(now);
        question.setPassedAt(null);
        question.setSortOrder(0);
        question.setCreatedAt(now);
        question.setUpdatedAt(now);
        return question;
    }

    private void requireErrorFocus(UserErrorType type) {
        if (type.getFocusType() == ReviewFocusType.EXPRESSION) {
            throw business("表达卡片不能追加错误记录");
        }
    }

    private BusinessException business(String message) {
        return new BusinessException(ErrorCode.BUSINESS_ERROR, message);
    }
}
