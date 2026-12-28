package com.sazare.service.review;

import com.sazare.exception.BusinessException;
import com.sazare.exception.ErrorCode;
import com.sazare.vo.ReviewAttemptVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Timeout(10)
class ReviewSubmissionServiceTest {

    private static final Instant START = Instant.parse("2026-12-26T11:44:11Z");

    private final AtomicInteger executions = new AtomicInteger();
    private Clock clock;
    private ReviewSubmissionService service;

    @BeforeEach
    void setUp() {
        clock = mock(Clock.class);
        when(clock.instant()).thenReturn(START);
        service = new ReviewSubmissionService(clock);
    }

    @Test
    void resentSubmissionShouldReturnFirstResultWithoutExecutingAgain() {
        ReviewAttemptVO first = service.executeOnce(60L, "a", this::nextResult);

        assertThat(service.executeOnce(60L, "a", this::nextResult)).isSameAs(first);
        assertThat(executions).hasValue(1);
    }

    @Test
    void differentSubmissionCardOrMissingIdShouldExecuteSeparately() {
        service.executeOnce(60L, "a", this::nextResult);
        service.executeOnce(60L, "b", this::nextResult);
        service.executeOnce(61L, "a", this::nextResult);
        service.executeOnce(60L, null, this::nextResult);
        service.executeOnce(60L, null, this::nextResult);

        assertThat(executions).hasValue(5);
    }

    @Test
    void resentSubmissionShouldWaitForFirstRequestInProgress() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CompletableFuture<ReviewAttemptVO> first = CompletableFuture.supplyAsync(
                () -> service.executeOnce(60L, "a", () -> {
                    started.countDown();
                    await(release);
                    return nextResult();
                }));
        started.await();
        AtomicReference<ReviewAttemptVO> resentResult = new AtomicReference<>();
        Thread resent = Thread.ofPlatform().start(
                () -> resentResult.set(service.executeOnce(60L, "a", this::nextResult)));
        while (resent.getState() != Thread.State.WAITING) {
            Thread.sleep(5);
        }

        release.countDown();
        resent.join();

        assertThat(resentResult.get()).isNotNull().isSameAs(first.join());
        assertThat(executions).hasValue(1);
    }

    @Test
    void failedSubmissionShouldKeepBusinessErrorAndAllowRetry() {
        assertThatThrownBy(() -> service.executeOnce(60L, "a", () -> {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "复习 AI 评分失败");
        })).isInstanceOf(BusinessException.class).hasMessageContaining("复习 AI 评分失败");

        assertThat(service.executeOnce(60L, "a", this::nextResult)).isNotNull();
        assertThat(executions).hasValue(1);
    }

    @Test
    void resultShouldExpireAfterThirtyMinutes() {
        service.executeOnce(60L, "a", this::nextResult);
        when(clock.instant()).thenReturn(START.plus(Duration.ofMinutes(30)));
        service.executeOnce(60L, "a", this::nextResult);
        assertThat(executions).hasValue(1);

        when(clock.instant()).thenReturn(START.plus(Duration.ofMinutes(31)));
        service.executeOnce(60L, "a", this::nextResult);
        assertThat(executions).hasValue(2);
    }

    private ReviewAttemptVO nextResult() {
        return new ReviewAttemptVO(
                (long) executions.incrementAndGet(), 4, "PASS", true, null, null, null, null, null, null, null, null, null, null);
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }
}
