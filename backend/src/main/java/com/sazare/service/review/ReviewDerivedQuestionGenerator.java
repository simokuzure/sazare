package com.sazare.service.review;

import com.sazare.dto.ReviewCycleProgressRow;
import com.sazare.entity.ErrorType;
import com.sazare.entity.ReviewCard;
import com.sazare.entity.ReviewCycle;
import com.sazare.entity.User;
import com.sazare.entity.UserErrorType;
import com.sazare.exception.BusinessException;
import com.sazare.exception.ErrorCode;
import com.sazare.service.review.ReviewDerivedQuestionService.GeneratedQuestionIds;
import com.sazare.service.review.ReviewDerivedQuestionService.PreparedDerivedQuestion;
import com.sazare.vo.ReviewDerivedQuestionGenerationVO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;

/**
 * 衍生题生成流程编排：AI 生成在事务外执行，入库前重新加锁校验周期状态，防止并发作答导致重复生成。
 */
@Service
public class ReviewDerivedQuestionGenerator {

    private static final String CARD_ACTIVE = "ACTIVE";
    private static final String GENERATION_SUCCEEDED = "SUCCEEDED";

    private final ReviewDerivedQuestionService derivedQuestionService;
    private final ReviewEntityLoader entityLoader;
    private final ReviewCycleStateService cycleStateService;
    private final TransactionTemplate transactionTemplate;

    public ReviewDerivedQuestionGenerator(
            ReviewDerivedQuestionService derivedQuestionService,
            ReviewEntityLoader entityLoader,
            ReviewCycleStateService cycleStateService,
            TransactionTemplate transactionTemplate
    ) {
        this.derivedQuestionService = derivedQuestionService;
        this.entityLoader = entityLoader;
        this.cycleStateService = cycleStateService;
        this.transactionTemplate = transactionTemplate;
    }

    public ReviewDerivedQuestionGenerationVO generate(Long cardId) {
        DerivedGenerationContext context = transactionTemplate.execute(status -> loadContext(cardId));
        PreparedDerivedQuestion prepared = derivedQuestionService.prepare(
                context.cycle(), context.userErrorType(), context.errorType());
        DerivedQuestionWriteResult result = transactionTemplate.execute(status -> savePrepared(
                context.card().getId(), context.user().getId(), context.cycle().getId(), prepared));
        return new ReviewDerivedQuestionGenerationVO(
                result.ids().questionId(), result.ids().cycleQuestionId(), GENERATION_SUCCEEDED);
    }

    /**
     * 复习作答后周期需要衍生题时调用，返回生成后的最新进度。
     */
    public ReviewCycleProgressRow generateForCycle(
            Long cardId,
            Long userId,
            ReviewCycle cycle,
            UserErrorType userErrorType,
            ErrorType errorType
    ) {
        PreparedDerivedQuestion prepared = derivedQuestionService.prepare(cycle, userErrorType, errorType);
        DerivedQuestionWriteResult result = transactionTemplate.execute(
                status -> savePrepared(cardId, userId, cycle.getId(), prepared));
        return result.progress();
    }

    private DerivedGenerationContext loadContext(Long cardId) {
        User user = entityLoader.requireLocalUser();
        ReviewCard card = entityLoader.requireCardForUpdate(cardId, user.getId());
        if (!CARD_ACTIVE.equals(card.getStatus())) {
            throw business("已掌握卡片不能生成衍生题");
        }
        ReviewCycle cycle = entityLoader.requireCurrentCycleForUpdate(card.getId());
        UserErrorType userErrorType = entityLoader.requireUserErrorType(card, user.getId());
        ErrorType errorType = entityLoader.requireErrorType(userErrorType.getErrorTypeId());
        if (!cycleStateService.requiresDerivedQuestion(cycle, cycleStateService.loadProgress(cycle))) {
            throw business("当前周期不需要生成衍生题");
        }
        return new DerivedGenerationContext(user, card, cycle, userErrorType, errorType);
    }

    private DerivedQuestionWriteResult savePrepared(
            Long cardId,
            Long userId,
            Long expectedCycleId,
            PreparedDerivedQuestion prepared
    ) {
        ReviewCard card = entityLoader.requireCardForUpdate(cardId, userId);
        if (!CARD_ACTIVE.equals(card.getStatus())) {
            throw business("已掌握卡片不能生成衍生题");
        }
        ReviewCycle cycle = entityLoader.requireCurrentCycleForUpdate(card.getId());
        if (!cycle.getId().equals(expectedCycleId)
                || !cycleStateService.requiresDerivedQuestion(cycle, cycleStateService.loadProgress(cycle))) {
            throw business("复习周期已变化，当前不需要生成衍生题");
        }

        GeneratedQuestionIds ids = derivedQuestionService.save(cycle, prepared, LocalDateTime.now());
        return new DerivedQuestionWriteResult(ids, cycleStateService.loadProgress(cycle));
    }

    private BusinessException business(String message) {
        return new BusinessException(ErrorCode.BUSINESS_ERROR, message);
    }

    private record DerivedGenerationContext(
            User user,
            ReviewCard card,
            ReviewCycle cycle,
            UserErrorType userErrorType,
            ErrorType errorType
    ) {
    }

    private record DerivedQuestionWriteResult(
            GeneratedQuestionIds ids,
            ReviewCycleProgressRow progress
    ) {
    }
}
