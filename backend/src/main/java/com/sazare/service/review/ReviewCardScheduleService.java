package com.sazare.service.review;

import com.sazare.dto.ReviewSchedulingEvent;
import com.sazare.entity.ReviewAttempt;
import com.sazare.entity.ReviewCard;
import com.sazare.mapper.ReviewAttemptMapper;
import com.sazare.mapper.ReviewCardMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 复习卡片的 FSRS 调度与作答记录写入，正式复习与练习出错共用。
 */
@Service
public class ReviewCardScheduleService {

    private static final String CARD_ACTIVE = "ACTIVE";
    private static final String CARD_MASTERED = "MASTERED";

    private final FsrsScheduler fsrsScheduler;
    private final ReviewCardMapper reviewCardMapper;
    private final ReviewAttemptMapper reviewAttemptMapper;

    public ReviewCardScheduleService(
            FsrsScheduler fsrsScheduler,
            ReviewCardMapper reviewCardMapper,
            ReviewAttemptMapper reviewAttemptMapper
    ) {
        this.fsrsScheduler = fsrsScheduler;
        this.reviewCardMapper = reviewCardMapper;
        this.reviewAttemptMapper = reviewAttemptMapper;
    }

    /**
     * 尚无 FSRS 记忆状态的旧卡片（SM-2 时代创建）需要用历史作答重放出初始状态。
     */
    public FsrsResult schedule(ReviewCard card, int quality, LocalDateTime occurredAt) {
        List<ReviewSchedulingEvent> history = card.getFsrsStability() == null
                ? reviewAttemptMapper.selectSchedulingHistory(card.getId())
                : List.of();
        return fsrsScheduler.schedule(card, quality, history, occurredAt);
    }

    public void updateCard(
            ReviewCard card,
            FsrsResult scheduled,
            boolean completed,
            LocalDateTime dueAt,
            LocalDateTime now
    ) {
        reviewCardMapper.updateSchedule(
                card.getId(), completed ? CARD_MASTERED : CARD_ACTIVE, scheduled.easeFactor(), scheduled.repetitionCount(),
                scheduled.intervalDays(), scheduled.lapseCount(), dueAt, now, completed ? now : null, now);
        reviewCardMapper.updateMemoryState(card.getId(), scheduled.stability(), scheduled.difficulty());
    }

    public void insertAttempt(
            Long userId,
            Long cardId,
            Long cycleId,
            Long cycleQuestionId,
            Long userAnswerId,
            String source,
            String result,
            int quality,
            boolean resolved,
            String feedback,
            FsrsResult scheduled,
            int cycleSuccessCount,
            LocalDateTime nextDueAt,
            LocalDateTime now
    ) {
        ReviewAttempt attempt = new ReviewAttempt();
        attempt.setUserId(userId);
        attempt.setReviewCardId(cardId);
        attempt.setReviewCycleId(cycleId);
        attempt.setReviewCycleQuestionId(cycleQuestionId);
        attempt.setUserAnswerId(userAnswerId);
        attempt.setAttemptSource(source);
        attempt.setResult(result);
        attempt.setSm2Quality(quality);
        attempt.setTargetErrorResolved(resolved);
        attempt.setAiFeedback(feedback);
        attempt.setEaseFactorAfter(scheduled.easeFactor());
        attempt.setRepetitionCountAfter(scheduled.repetitionCount());
        attempt.setIntervalDaysAfter(scheduled.intervalDays());
        attempt.setFsrsRating(scheduled.rating());
        attempt.setFsrsStabilityAfter(scheduled.stability());
        attempt.setFsrsDifficultyAfter(scheduled.difficulty());
        attempt.setCycleSuccessCountAfter(cycleSuccessCount);
        attempt.setNextDueAt(nextDueAt);
        attempt.setCreatedAt(now);
        reviewAttemptMapper.insertAttempt(attempt);
    }
}
