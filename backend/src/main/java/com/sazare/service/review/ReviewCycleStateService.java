package com.sazare.service.review;

import com.sazare.dto.ReviewCycleProgressRow;
import com.sazare.entity.ReviewCycle;
import com.sazare.entity.ReviewCycleQuestion;
import com.sazare.exception.BusinessException;
import com.sazare.exception.ErrorCode;
import com.sazare.mapper.ReviewCycleQuestionMapper;
import com.sazare.vo.ReviewCycleProgressVO;
import org.springframework.stereotype.Service;

/**
 * 复习周期的状态规则：进度统计、完成判定、是否需要衍生题，以及下一道可作答题目的选择顺序。
 * <p>
 * 出题顺序固定为：最近答错的重试题 → 随机未作答原题 → 进行中的衍生题。
 * 展示当前题目与校验作答资格必须使用同一顺序，因此放在同一个类中维护。
 */
@Service
public class ReviewCycleStateService {

    private static final String CYCLE_IN_PROGRESS = "IN_PROGRESS";
    private static final String QUESTION_ORIGINAL = "ORIGINAL";
    private static final String STATUS_PENDING = "PENDING";
    private static final String STATUS_PASSED = "PASSED";

    private final ReviewCycleQuestionMapper reviewCycleQuestionMapper;

    public ReviewCycleStateService(ReviewCycleQuestionMapper reviewCycleQuestionMapper) {
        this.reviewCycleQuestionMapper = reviewCycleQuestionMapper;
    }

    public ReviewCycleProgressRow loadProgress(ReviewCycle cycle) {
        return reviewCycleQuestionMapper.selectProgress(cycle.getId(), cycle.getVerificationRequiredAfter());
    }

    public ReviewCycleProgressRow emptyProgress() {
        ReviewCycleProgressRow progress = new ReviewCycleProgressRow();
        progress.setOriginalQuestionCount(0);
        progress.setOriginalPassedCount(0);
        progress.setRetryQuestionCount(0);
        progress.setPendingQuestionCount(0);
        progress.setActiveQuestionCount(0);
        progress.setDerivedQuestionCount(0);
        progress.setVerifiedDerivedPassedCount(0);
        return progress;
    }

    public boolean requiresDerivedQuestion(ReviewCycle cycle, ReviewCycleProgressRow progress) {
        boolean allOriginalsPassed = progress.getOriginalQuestionCount() > 0
                && progress.getOriginalQuestionCount().equals(progress.getOriginalPassedCount());
        boolean noUnfinishedQuestion = progress.getActiveQuestionCount() == 0;
        return allOriginalsPassed && noUnfinishedQuestion && netSuccessCount(cycle) < effectiveTarget(cycle);
    }

    public boolean isCycleComplete(ReviewCycle cycle, ReviewCycleProgressRow progress) {
        return progress.getOriginalQuestionCount() > 0
                && progress.getOriginalQuestionCount().equals(progress.getOriginalPassedCount())
                && netSuccessCount(cycle) >= effectiveTarget(cycle)
                && progress.getActiveQuestionCount() == 0;
    }

    public ReviewCycleProgressVO toProgressVO(ReviewCycle cycle, ReviewCycleProgressRow progress) {
        if (cycle == null) {
            return null;
        }
        return new ReviewCycleProgressVO(
                cycle.getCycleNo(), cycle.getSuccessfulReviewCount(), cycle.getFailedReviewCount(),
                netSuccessCount(cycle), effectiveTarget(cycle),
                progress.getOriginalQuestionCount(), progress.getOriginalPassedCount(),
                progress.getRetryQuestionCount(), progress.getPendingQuestionCount(),
                cycle.getTargetSuccessCount(), effectiveTarget(cycle) - cycle.getTargetSuccessCount());
    }

    public ReviewCycleQuestion selectCurrentQuestion(ReviewCycle cycle) {
        if (cycle == null || !CYCLE_IN_PROGRESS.equals(cycle.getStatus())) {
            return null;
        }
        ReviewCycleQuestion question = reviewCycleQuestionMapper.selectLatestRetry(cycle.getId());
        if (question != null) {
            return question;
        }
        question = reviewCycleQuestionMapper.selectRandomPendingOriginal(cycle.getId());
        return question != null ? question : reviewCycleQuestionMapper.selectActiveDerived(cycle.getId());
    }

    /**
     * 未作答原题可以任意顺序作答（展示时随机选取），因此只要求它仍是 PENDING；其它情况必须与出题顺序一致。
     */
    public void validateAttemptEligibility(ReviewCycle cycle, ReviewCycleQuestion requested) {
        if (requested == null || STATUS_PASSED.equals(requested.getReviewStatus())) {
            throw business("复习题不存在或当前不可作答");
        }
        ReviewCycleQuestion retry = reviewCycleQuestionMapper.selectLatestRetry(cycle.getId());
        if (retry != null && !retry.getId().equals(requested.getId())) {
            throw business("请先重试最近答错的题目");
        }
        if (retry != null) {
            return;
        }
        if (QUESTION_ORIGINAL.equals(requested.getQuestionRole()) && STATUS_PENDING.equals(requested.getReviewStatus())) {
            return;
        }
        ReviewCycleQuestion pendingOriginal = reviewCycleQuestionMapper.selectRandomPendingOriginal(cycle.getId());
        ReviewCycleQuestion activeDerived = reviewCycleQuestionMapper.selectActiveDerived(cycle.getId());
        if (pendingOriginal != null || activeDerived == null || !activeDerived.getId().equals(requested.getId())) {
            throw business("复习题当前不可作答");
        }
    }

    private int effectiveTarget(ReviewCycle cycle) {
        return ReviewTargetPolicy.effectiveTarget(cycle.getTargetSuccessCount(), cycle.getFailedReviewCount());
    }

    private int netSuccessCount(ReviewCycle cycle) {
        return cycle.getSuccessfulReviewCount() - cycle.getFailedReviewCount();
    }

    private BusinessException business(String message) {
        return new BusinessException(ErrorCode.BUSINESS_ERROR, message);
    }
}
