package com.sazare.service.impl;

import com.sazare.dto.ReviewAttemptHistoryRow;
import com.sazare.dto.ReviewAttemptRequest;
import com.sazare.dto.ReviewCardListRow;
import com.sazare.dto.ReviewCardQueryRequest;
import com.sazare.dto.ReviewCycleProgressRow;
import com.sazare.entity.ErrorType;
import com.sazare.entity.Question;
import com.sazare.entity.ReviewCard;
import com.sazare.entity.ReviewCycle;
import com.sazare.entity.ReviewCycleQuestion;
import com.sazare.entity.User;
import com.sazare.entity.UserErrorType;
import com.sazare.exception.BusinessException;
import com.sazare.exception.ErrorCode;
import com.sazare.mapper.ReviewAttemptMapper;
import com.sazare.mapper.ReviewCardMapper;
import com.sazare.mapper.ReviewCycleMapper;
import com.sazare.mapper.TagMapper;
import com.sazare.mapper.UserErrorTypeMapper;
import com.sazare.service.ReviewService;
import com.sazare.service.review.ExpressionReviewCardCreator;
import com.sazare.service.review.FsrsScheduler;
import com.sazare.service.review.ReviewAttemptService;
import com.sazare.service.review.ReviewCycleStateService;
import com.sazare.service.review.ReviewDerivedQuestionGenerator;
import com.sazare.service.review.ReviewEntityLoader;
import com.sazare.service.review.ReviewPracticeErrorRecorder;
import com.sazare.service.review.ReviewTargetPolicy;
import com.sazare.util.QuestionVOConverter;
import com.sazare.vo.PageVO;
import com.sazare.vo.ReviewAttemptHistoryVO;
import com.sazare.vo.ReviewAttemptVO;
import com.sazare.vo.ReviewCardDetailVO;
import com.sazare.vo.ReviewCardListVO;
import com.sazare.vo.ReviewCycleProgressVO;
import com.sazare.vo.ReviewDerivedQuestionGenerationVO;
import com.sazare.vo.ReviewQuestionVO;
import com.sazare.vo.TagVO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class ReviewServiceImpl implements ReviewService {

    private static final String CARD_MASTERED = "MASTERED";
    private static final String STATE_MASTERED = "MASTERED";
    private static final String STATE_WAITING = "WAITING";
    private static final String STATE_READY = "READY";
    private static final String STATE_DERIVED_GENERATION_REQUIRED = "DERIVED_GENERATION_REQUIRED";
    private static final String SCHEDULER_SM2 = "SM2";
    private static final String SCHEDULER_FSRS6 = "FSRS6";

    private final ReviewCardMapper reviewCardMapper;
    private final ReviewCycleMapper reviewCycleMapper;
    private final ReviewAttemptMapper reviewAttemptMapper;
    private final UserErrorTypeMapper userErrorTypeMapper;
    private final TagMapper tagMapper;
    private final ReviewEntityLoader entityLoader;
    private final ReviewCycleStateService cycleStateService;
    private final ReviewAttemptService attemptService;
    private final ReviewDerivedQuestionGenerator derivedQuestionGenerator;
    private final ReviewPracticeErrorRecorder practiceErrorRecorder;
    private final ExpressionReviewCardCreator expressionCardCreator;

    public ReviewServiceImpl(
            ReviewCardMapper reviewCardMapper,
            ReviewCycleMapper reviewCycleMapper,
            ReviewAttemptMapper reviewAttemptMapper,
            UserErrorTypeMapper userErrorTypeMapper,
            TagMapper tagMapper,
            ReviewEntityLoader entityLoader,
            ReviewCycleStateService cycleStateService,
            ReviewAttemptService attemptService,
            ReviewDerivedQuestionGenerator derivedQuestionGenerator,
            ReviewPracticeErrorRecorder practiceErrorRecorder,
            ExpressionReviewCardCreator expressionCardCreator
    ) {
        this.reviewCardMapper = reviewCardMapper;
        this.reviewCycleMapper = reviewCycleMapper;
        this.reviewAttemptMapper = reviewAttemptMapper;
        this.userErrorTypeMapper = userErrorTypeMapper;
        this.tagMapper = tagMapper;
        this.entityLoader = entityLoader;
        this.cycleStateService = cycleStateService;
        this.attemptService = attemptService;
        this.derivedQuestionGenerator = derivedQuestionGenerator;
        this.practiceErrorRecorder = practiceErrorRecorder;
        this.expressionCardCreator = expressionCardCreator;
    }

    @Override
    public PageVO<ReviewCardListVO> listReviewCards(ReviewCardQueryRequest request) {
        User user = entityLoader.requireLocalUser();
        LocalDateTime now = LocalDateTime.now();
        long total = reviewCardMapper.countCards(
                user.getId(), request.status(), request.learningMode(), request.focusType(),
                request.dueOnly(), request.waitingOnly(), now);
        if (total == 0) {
            return new PageVO<>(List.of(), request.page(), request.size(), 0);
        }
        long offset = (long) (request.page() - 1) * request.size();
        List<ReviewCardListVO> items = reviewCardMapper.selectCardList(
                        user.getId(), request.status(), request.learningMode(), request.focusType(),
                        request.dueOnly(), request.waitingOnly(), now, request.size(), offset)
                .stream()
                .map(this::toCardListVO)
                .toList();
        return new PageVO<>(items, request.page(), request.size(), total);
    }

    @Override
    public ReviewCardDetailVO getReviewCard(Long cardId, boolean earlyReview) {
        User user = entityLoader.requireLocalUser();
        ReviewCard card = entityLoader.requireCard(cardId, user.getId());
        UserErrorType userErrorType = entityLoader.requireUserErrorType(card, user.getId());
        ErrorType errorType = entityLoader.loadErrorType(userErrorType);
        ReviewCycle cycle = reviewCycleMapper.selectLatestByCardId(card.getId());
        ReviewCycleProgressRow progress = cycle == null
                ? cycleStateService.emptyProgress()
                : cycleStateService.loadProgress(cycle);

        String state;
        ReviewQuestionVO question = null;
        if (CARD_MASTERED.equals(card.getStatus())) {
            state = STATE_MASTERED;
        } else if (!earlyReview && card.getDueAt().isAfter(LocalDateTime.now())) {
            state = STATE_WAITING;
        } else {
            ReviewCycleQuestion selected = cycleStateService.selectCurrentQuestion(cycle);
            if (selected == null) {
                state = STATE_DERIVED_GENERATION_REQUIRED;
            } else {
                state = STATE_READY;
                question = toReviewQuestionVO(selected);
            }
        }
        List<ReviewAttemptHistoryVO> reviewAttempts = reviewAttemptMapper
                .selectReviewHistory(card.getId(), user.getId())
                .stream()
                .map(this::toReviewAttemptHistoryVO)
                .toList();
        return new ReviewCardDetailVO(
                card.getId(), card.getUserErrorTypeId(), userErrorType.getFocusType(),
                userErrorType.getName(), userErrorType.getDescription(), userErrorType.getOriginalExpression(),
                errorType == null ? null : errorType.getId(),
                errorType == null ? null : errorType.getCode(),
                errorType == null ? null : errorType.getName(), card.getStatus(), card.getEaseFactor(),
                card.getRepetitionCount(), card.getIntervalDays(), card.getLapseCount(), card.getDueAt(),
                card.getLastReviewedAt(), card.getMasteredAt(), state,
                cycleStateService.toProgressVO(cycle, progress), question, reviewAttempts,
                card.getFsrsStability() == null && CARD_MASTERED.equals(card.getStatus())
                        ? SCHEDULER_SM2 : SCHEDULER_FSRS6,
                card.getFsrsStability(), card.getFsrsDifficulty(), FsrsScheduler.DESIRED_RETENTION
        );
    }

    @Override
    @Transactional
    public void deleteReviewCard(Long cardId) {
        User user = entityLoader.requireLocalUser();
        LocalDateTime now = LocalDateTime.now();
        ReviewCard card = entityLoader.requireCardForUpdate(cardId, user.getId());
        if (reviewCardMapper.logicalDelete(card.getId(), user.getId(), now) != 1
                || userErrorTypeMapper.archiveByIdAndUserId(card.getUserErrorTypeId(), user.getId(), now) != 1) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "复习卡片不存在或已删除");
        }
    }

    @Override
    public ReviewAttemptVO submitReviewAttempt(Long cardId, ReviewAttemptRequest request) {
        return attemptService.submit(cardId, request);
    }

    @Override
    public ReviewDerivedQuestionGenerationVO generateDerivedQuestion(Long cardId) {
        return derivedQuestionGenerator.generate(cardId);
    }

    @Override
    @Transactional
    public ReviewCard recordPracticeError(
            Long userId,
            Long userAnswerId,
            Long questionId,
            Long userErrorTypeId,
            LocalDateTime occurredAt
    ) {
        return practiceErrorRecorder.recordPracticeError(
                userId, userAnswerId, questionId, userErrorTypeId, occurredAt);
    }

    @Override
    @Transactional
    public void recordPracticeErrors(
            Long userId,
            Long userAnswerId,
            List<Long> questionIds,
            Long userErrorTypeId,
            LocalDateTime occurredAt
    ) {
        practiceErrorRecorder.recordPracticeErrors(userId, userAnswerId, questionIds, userErrorTypeId, occurredAt);
    }

    @Override
    @Transactional
    public ReviewCard recordChatImportErrors(Long userId, List<Long> questionIds,
                                             Long userErrorTypeId, String severity, LocalDateTime now) {
        return practiceErrorRecorder.recordChatImportErrors(userId, questionIds, userErrorTypeId, severity, now);
    }

    @Override
    @Transactional
    public ReviewCard createExpressionCard(Long userId, Long questionId, Long userErrorTypeId, LocalDateTime now) {
        return expressionCardCreator.create(userId, questionId, userErrorTypeId, now);
    }

    private ReviewQuestionVO toReviewQuestionVO(ReviewCycleQuestion cycleQuestion) {
        Question question = entityLoader.requireQuestion(cycleQuestion.getQuestionId());
        List<TagVO> tags = tagMapper.selectEnabledTagsByQuestionId(question.getId()).stream()
                .map(QuestionVOConverter::toTagVO)
                .toList();
        return new ReviewQuestionVO(
                cycleQuestion.getId(), question.getId(), cycleQuestion.getQuestionRole(), question.getSourceText(),
                question.getContextText(), question.getLevel(), question.getDifficulty(), question.getGrammarPoint(),
                question.getSpoken(), question.getBusiness(), question.getExam(), tags, cycleQuestion.getAttemptCount());
    }

    private ReviewCardListVO toCardListVO(ReviewCardListRow row) {
        int effectiveTarget = row.getTargetSuccessCount() == 0
                ? 0
                : ReviewTargetPolicy.effectiveTarget(row.getTargetSuccessCount(), row.getFailedReviewCount());
        ReviewCycleProgressVO progress = new ReviewCycleProgressVO(
                row.getCycleNo(), row.getSuccessfulReviewCount(), row.getFailedReviewCount(),
                row.getSuccessfulReviewCount() - row.getFailedReviewCount(),
                effectiveTarget,
                row.getOriginalQuestionCount(), row.getOriginalPassedCount(), row.getRetryQuestionCount(),
                row.getPendingQuestionCount(), row.getTargetSuccessCount(),
                row.getTargetSuccessCount() == 0 ? 0 : effectiveTarget - row.getTargetSuccessCount());
        return new ReviewCardListVO(
                row.getId(), row.getUserErrorTypeId(), row.getFocusType(), row.getErrorTypeId(), row.getErrorTypeCode(),
                row.getErrorTypeName(), row.getUserErrorTypeName(), row.getUserErrorTypeDescription(),
                row.getStatus(), row.getDueAt(), progress, row.getLastReviewedAt(), row.getMasteredAt());
    }

    private ReviewAttemptHistoryVO toReviewAttemptHistoryVO(ReviewAttemptHistoryRow row) {
        return new ReviewAttemptHistoryVO(
                row.getId(), row.getCycleNo(), row.getQuestionRole(), row.getSourceText(), row.getReferenceAnswer(),
                row.getAnswerText(), row.getResult(), row.getTotalScore(), row.getQuality(), row.getCreatedAt()
        );
    }
}
