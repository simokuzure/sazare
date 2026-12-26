package com.sazare.service.review;

import com.sazare.vo.ReviewAttemptVO;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * 复习作答的提交幂等：手机切到后台会断开连接，但服务端仍会完成评分并推进卡片，
 * 客户端重发同一提交标识时返回首次结果，首次仍在处理则等待它完成。
 * <p>
 * 结果只暂存在进程内：云端单实例部署，重发通常在数十秒内到达；实例重启后丢失的只是重发结果，作答记录不受影响。
 */
@Service
public class ReviewSubmissionService {

    private static final Duration RESULT_TTL = Duration.ofMinutes(30);

    private final Clock clock;
    private final Map<SubmissionKey, Submission> submissions = new ConcurrentHashMap<>();

    public ReviewSubmissionService(Clock clock) {
        this.clock = clock;
    }

    /**
     * 未携带提交标识的请求直接执行，不做幂等处理；执行失败不暂存，允许用同一标识重试。
     */
    public ReviewAttemptVO executeOnce(Long cardId, String submissionId, Supplier<ReviewAttemptVO> action) {
        if (submissionId == null) {
            return action.get();
        }
        Instant now = clock.instant();
        submissions.values().removeIf(submission -> submission.createdAt().plus(RESULT_TTL).isBefore(now));

        SubmissionKey key = new SubmissionKey(cardId, submissionId);
        Submission current = new Submission(now, new CompletableFuture<>());
        Submission existing = submissions.putIfAbsent(key, current);
        if (existing != null) {
            return awaitResult(existing.result());
        }
        try {
            ReviewAttemptVO result = action.get();
            current.result().complete(result);
            return result;
        } catch (RuntimeException | Error exception) {
            submissions.remove(key, current);
            current.result().completeExceptionally(exception);
            throw exception;
        }
    }

    private ReviewAttemptVO awaitResult(CompletableFuture<ReviewAttemptVO> result) {
        try {
            return result.join();
        } catch (CompletionException exception) {
            // 还原首次请求的原始异常，保证业务错误仍按统一格式返回。
            if (exception.getCause() instanceof RuntimeException cause) {
                throw cause;
            }
            throw exception;
        }
    }

    private record SubmissionKey(Long cardId, String submissionId) {
    }

    private record Submission(Instant createdAt, CompletableFuture<ReviewAttemptVO> result) {
    }
}
