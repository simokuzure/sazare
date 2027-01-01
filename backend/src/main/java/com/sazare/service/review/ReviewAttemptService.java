package com.sazare.service.review;

import com.sazare.common.ReviewFocusType;
import com.sazare.dto.AiAnswerErrorAnalysisDTO;
import com.sazare.dto.AiErrorTypeOptionDTO;
import com.sazare.dto.AiReviewDTO;
import com.sazare.dto.ReviewAttemptRequest;
import com.sazare.dto.ReviewCycleProgressRow;
import com.sazare.entity.ErrorType;
import com.sazare.entity.Question;
import com.sazare.entity.QuestionAnswer;
import com.sazare.entity.ReviewCard;
import com.sazare.entity.ReviewCycle;
import com.sazare.entity.ReviewCycleQuestion;
import com.sazare.entity.User;
import com.sazare.entity.UserAnswer;
import com.sazare.entity.UserErrorType;
import com.sazare.exception.BusinessException;
import com.sazare.exception.ErrorCode;
import com.sazare.mapper.ReviewCycleMapper;
import com.sazare.mapper.ReviewCycleQuestionMapper;
import com.sazare.mapper.UserAnswerMapper;
import com.sazare.service.review.ReviewAnswerScorer.ScoredReview;
import com.sazare.util.ExpressionVariantsVOConverter;
import com.sazare.util.QuestionVOConverter;
import com.sazare.util.ReviewDueAtCalculator;
import com.sazare.vo.AnswerErrorAnalysisVO;
import com.sazare.vo.AnswerScoresVO;
import com.sazare.vo.ReviewAttemptVO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 正式复习作答：AI 评分在事务外执行，写入作答、推进周期与 FSRS 调度在同一事务内完成；
 * 周期需要衍生题时随后尝试生成，生成失败不影响本次作答结果。
 */
@Service
public class ReviewAttemptService {

    private static final String CARD_ACTIVE = "ACTIVE";
    private static final String CARD_MASTERED = "MASTERED";
    private static final String QUESTION_ORIGINAL = "ORIGINAL";
    private static final String STATUS_RETRY = "RETRY";
    private static final String STATUS_PASSED = "PASSED";
    private static final String RESULT_PASS = "PASS";
    private static final String RESULT_FAIL = "FAIL";
    private static final String ATTEMPT_SOURCE_REVIEW = "REVIEW";
    private static final String ANSWER_STATUS_SUBMITTED = "SUBMITTED";
    private static final String GENERATION_NOT_REQUIRED = "NOT_REQUIRED";
    private static final String GENERATION_PENDING = "PENDING";
    private static final int PASS_QUALITY_THRESHOLD = 3;
    private static final int SCORE_DIMENSION_COUNT = 4;

    private final ReviewEntityLoader entityLoader;
    private final ReviewCycleMapper reviewCycleMapper;
    private final ReviewCycleQuestionMapper reviewCycleQuestionMapper;
    private final UserAnswerMapper userAnswerMapper;
    private final ReviewAnswerScorer answerScorer;
    private final ReviewCycleStateService cycleStateService;
    private final ReviewCardScheduleService cardScheduleService;
    private final ReviewSubmissionService submissionService;
    private final TransactionTemplate transactionTemplate;

    public ReviewAttemptService(
            ReviewEntityLoader entityLoader,
            ReviewCycleMapper reviewCycleMapper,
            ReviewCycleQuestionMapper reviewCycleQuestionMapper,
            UserAnswerMapper userAnswerMapper,
            ReviewAnswerScorer answerScorer,
            ReviewCycleStateService cycleStateService,
            ReviewCardScheduleService cardScheduleService,
            ReviewSubmissionService submissionService,
            TransactionTemplate transactionTemplate
    ) {
        this.entityLoader = entityLoader;
        this.reviewCycleMapper = reviewCycleMapper;
        this.reviewCycleQuestionMapper = reviewCycleQuestionMapper;
        this.userAnswerMapper = userAnswerMapper;
        this.answerScorer = answerScorer;
        this.cycleStateService = cycleStateService;
        this.cardScheduleService = cardScheduleService;
        this.submissionService = submissionService;
        this.transactionTemplate = transactionTemplate;
    }

    public ReviewAttemptVO submit(Long cardId, ReviewAttemptRequest request) {
        return submissionService.executeOnce(
                cardId, request.submissionId(), () -> scoreAndSave(cardId, request));
    }

    private ReviewAttemptVO scoreAndSave(Long cardId, ReviewAttemptRequest request) {
        ReviewAttemptContext context = loadContext(cardId, request);
        ScoredReview scored = answerScorer.score(
                context.userErrorType(), context.errorType(), context.targetExpression(), context.question(),
                context.standardAnswers(), request.answerText());
        AiReviewDTO review = scored.review();

        ReviewAttemptWriteResult writeResult = transactionTemplate.execute(
                status -> saveAttempt(context, request, review));
        // 衍生题由客户端看到评分后另行请求生成：在这里等待会拖慢评分显示，
        // 而 Cloud Run 返回响应后会限制 CPU，也不能交给进程内线程继续执行。
        String generationStatus = writeResult.requiresDerivedQuestion() ? GENERATION_PENDING : GENERATION_NOT_REQUIRED;

        return new ReviewAttemptVO(
                writeResult.userAnswer().getId(), review.quality(), writeResult.passed() ? RESULT_PASS : RESULT_FAIL,
                review.targetErrorResolved(), review.feedback(), new AnswerScoresVO(
                        review.scores().grammarVocabularyScore(),
                        review.scores().naturalFluencyScore(),
                        review.scores().scenarioAdaptationScore(),
                        review.scores().informationCompletenessScore()
                ), writeResult.totalScore(),
                toErrorAnalysisVO(review.errorAnalysis(), scored.errorTypesByCode()),
                ExpressionVariantsVOConverter.toVO(
                        review.expressionVariants(), review.errorAnalysis().isEmpty(), context.standardAnswers()),
                cycleStateService.toProgressVO(writeResult.cycle(), writeResult.progress()), writeResult.nextDueAt(),
                writeResult.completed() ? CARD_MASTERED : CARD_ACTIVE,
                context.standardAnswers().stream().map(QuestionVOConverter::toAnswerVO).toList(), generationStatus
        );
    }

    private ReviewAttemptContext loadContext(Long cardId, ReviewAttemptRequest request) {
        User user = entityLoader.requireLocalUser();
        ReviewCard card = entityLoader.requireCard(cardId, user.getId());
        requireReadyCard(card, LocalDateTime.now(), request.earlyReview());
        ReviewCycle cycle = reviewCycleMapper.selectCurrentByCardId(card.getId());
        if (cycle == null) {
            throw business("复习卡片没有进行中的周期");
        }
        ReviewCycleQuestion cycleQuestion = reviewCycleQuestionMapper
                .selectByIdAndCycleId(request.cycleQuestionId(), cycle.getId());
        cycleStateService.validateAttemptEligibility(cycle, cycleQuestion);
        Question question = entityLoader.requireQuestion(cycleQuestion.getQuestionId());
        List<QuestionAnswer> standardAnswers = entityLoader.requireAnswers(question.getId());
        UserErrorType userErrorType = entityLoader.requireUserErrorType(card, user.getId());
        ErrorType errorType = entityLoader.loadErrorType(userErrorType);
        String targetExpression = userErrorType.getFocusType() == ReviewFocusType.EXPRESSION
                ? loadTargetExpression(cycleQuestion) : null;
        return new ReviewAttemptContext(
                user, card, cycle, question, standardAnswers, userErrorType, errorType, targetExpression);
    }

    /**
     * 表达卡片的目标说法是首个原题的主答案；衍生题换了具体内容，不能只凭衍生题的答案判断要练习什么。
     */
    private String loadTargetExpression(ReviewCycleQuestion cycleQuestion) {
        ReviewCycleQuestion original = reviewCycleQuestionMapper.selectAllByCycleId(cycleQuestion.getReviewCycleId())
                .stream()
                .filter(item -> QUESTION_ORIGINAL.equals(item.getQuestionRole()))
                .findFirst()
                .orElseThrow(() -> business("当前周期缺少原题"));
        return entityLoader.requireAnswers(original.getQuestionId()).stream()
                .filter(answer -> Boolean.TRUE.equals(answer.getPrimaryAnswer()))
                .map(QuestionAnswer::getAnswerText)
                .findFirst()
                .orElseThrow(() -> business("表达卡片缺少目标说法"));
    }

    /**
     * 事务内重新加锁读取卡片与周期：评分期间卡片可能已被其它请求推进，需按最新状态再次校验。
     */
    private ReviewAttemptWriteResult saveAttempt(
            ReviewAttemptContext context,
            ReviewAttemptRequest request,
            AiReviewDTO review
    ) {
        LocalDateTime now = LocalDateTime.now();
        ReviewCard card = entityLoader.requireCardForUpdate(context.card().getId(), context.user().getId());
        requireReadyCard(card, now, request.earlyReview());
        ReviewCycle cycle = entityLoader.requireCurrentCycleForUpdate(card.getId());
        if (!cycle.getId().equals(context.cycle().getId())) {
            throw business("复习周期已变化，请重新开始复习");
        }
        ReviewCycleQuestion cycleQuestion = reviewCycleQuestionMapper
                .selectByIdAndCycleId(request.cycleQuestionId(), cycle.getId());
        cycleStateService.validateAttemptEligibility(cycle, cycleQuestion);

        BigDecimal totalScore = calculateTotalScore(review);
        UserAnswer userAnswer = createSubmittedAnswer(
                context.user().getId(), context.question().getId(), context.userErrorType().getLearningMode(),
                request.answerText().trim(), now);
        userAnswerMapper.updateReviewed(
                userAnswer.getId(),
                review.scores().grammarVocabularyScore(),
                review.scores().naturalFluencyScore(),
                review.scores().scenarioAdaptationScore(),
                review.scores().informationCompletenessScore(),
                totalScore,
                review.feedback().trim(),
                now
        );
        boolean passed = review.quality() >= PASS_QUALITY_THRESHOLD;
        int successfulCount = cycle.getSuccessfulReviewCount() + (passed ? 1 : 0);
        int failedCount = cycle.getFailedReviewCount() + (passed ? 0 : 1);
        reviewCycleQuestionMapper.markAttempt(
                cycleQuestion.getId(), passed ? STATUS_PASSED : STATUS_RETRY,
                cycleQuestion.getAttemptCount() + 1, review.quality(), now, passed ? now : null, now);
        reviewCycleMapper.updateProgress(
                cycle.getId(), cycle.getTargetSuccessCount(), successfulCount, failedCount,
                cycle.getVerificationRequiredAfter(), now);
        cycle.setSuccessfulReviewCount(successfulCount);
        cycle.setFailedReviewCount(failedCount);

        FsrsResult scheduled = cardScheduleService.schedule(card, review.quality(), now);
        ReviewCycleProgressRow progress = cycleStateService.loadProgress(cycle);
        boolean completed = cycleStateService.isCycleComplete(cycle, progress);
        LocalDateTime nextDueAt = completed ? null : ReviewDueAtCalculator.calculate(now, scheduled.intervalDays());
        cardScheduleService.updateCard(card, scheduled, completed, nextDueAt, now);
        if (completed) {
            reviewCycleMapper.completeCycle(cycle.getId(), now);
        }

        cardScheduleService.insertAttempt(
                context.user().getId(), card.getId(), cycle.getId(), cycleQuestion.getId(), userAnswer.getId(),
                ATTEMPT_SOURCE_REVIEW, passed ? RESULT_PASS : RESULT_FAIL, review.quality(), passed, review.feedback(),
                scheduled, successfulCount, nextDueAt, now);
        return new ReviewAttemptWriteResult(
                card, cycle, userAnswer, progress, nextDueAt, totalScore, passed, completed,
                !completed && cycleStateService.requiresDerivedQuestion(cycle, progress));
    }

    private BigDecimal calculateTotalScore(AiReviewDTO review) {
        int sum = review.scores().grammarVocabularyScore()
                + review.scores().naturalFluencyScore()
                + review.scores().scenarioAdaptationScore()
                + review.scores().informationCompletenessScore();
        return BigDecimal.valueOf(sum)
                .divide(BigDecimal.valueOf(SCORE_DIMENSION_COUNT), 2, RoundingMode.HALF_UP);
    }

    private void requireReadyCard(ReviewCard card, LocalDateTime now, boolean earlyReview) {
        if (!CARD_ACTIVE.equals(card.getStatus())) {
            throw business("复习卡片已掌握");
        }
        if (card.getDueAt() == null || (!earlyReview && card.getDueAt().isAfter(now))) {
            throw business("复习卡片尚未到期");
        }
    }

    private UserAnswer createSubmittedAnswer(
            Long userId,
            Long questionId,
            String learningMode,
            String answerText,
            LocalDateTime now
    ) {
        UserAnswer answer = new UserAnswer();
        answer.setUserId(userId);
        answer.setQuestionId(questionId);
        answer.setLearningMode(learningMode);
        answer.setAnswerText(answerText);
        answer.setAnswerStatus(ANSWER_STATUS_SUBMITTED);
        answer.setDeleted(false);
        answer.setCreatedAt(now);
        answer.setUpdatedAt(now);
        userAnswerMapper.insertUserAnswer(answer);
        return answer;
    }

    private List<AnswerErrorAnalysisVO> toErrorAnalysisVO(
            List<AiAnswerErrorAnalysisDTO> errors,
            Map<String, AiErrorTypeOptionDTO> optionsByCode
    ) {
        return errors.stream().map(error -> {
            AiErrorTypeOptionDTO option = optionsByCode.get(error.errorTypeCode());
            return new AnswerErrorAnalysisVO(
                    "CANDIDATE", option.id(), option.code(), option.name(), error.original().trim(),
                    error.issue().trim(), error.suggestion().trim(), error.severity(),
                    error.suggestedUserErrorTypeName().trim(), error.suggestedUserErrorTypeDescription().trim());
        }).toList();
    }

    private BusinessException business(String message) {
        return new BusinessException(ErrorCode.BUSINESS_ERROR, message);
    }

    private record ReviewAttemptContext(
            User user,
            ReviewCard card,
            ReviewCycle cycle,
            Question question,
            List<QuestionAnswer> standardAnswers,
            UserErrorType userErrorType,
            ErrorType errorType,
            String targetExpression
    ) {
    }

    private record ReviewAttemptWriteResult(
            ReviewCard card,
            ReviewCycle cycle,
            UserAnswer userAnswer,
            ReviewCycleProgressRow progress,
            LocalDateTime nextDueAt,
            BigDecimal totalScore,
            boolean passed,
            boolean completed,
            boolean requiresDerivedQuestion
    ) {
    }
}
