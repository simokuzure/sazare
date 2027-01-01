package com.sazare.service.impl;

import com.sazare.common.ReviewFocusType;
import com.sazare.dto.AiErrorTypeOptionDTO;
import com.sazare.dto.ReviewAttemptHistoryRow;
import com.sazare.dto.ReviewAttemptRequest;
import com.sazare.dto.ReviewCycleProgressRow;
import com.sazare.entity.ErrorType;
import com.sazare.entity.Question;
import com.sazare.entity.QuestionAnswer;
import com.sazare.entity.ReviewCard;
import com.sazare.entity.ReviewCycle;
import com.sazare.entity.ReviewCycleQuestion;
import com.sazare.entity.Tag;
import com.sazare.entity.User;
import com.sazare.entity.UserAnswer;
import com.sazare.entity.UserErrorType;
import com.sazare.exception.BusinessException;
import com.sazare.mapper.ErrorTypeMapper;
import com.sazare.mapper.QuestionAnswerMapper;
import com.sazare.mapper.QuestionMapper;
import com.sazare.mapper.QuestionTagMapper;
import com.sazare.mapper.ReviewAttemptMapper;
import com.sazare.mapper.ReviewCardMapper;
import com.sazare.mapper.ReviewCycleMapper;
import com.sazare.mapper.ReviewCycleQuestionMapper;
import com.sazare.mapper.TagMapper;
import com.sazare.mapper.UserAnswerMapper;
import com.sazare.mapper.UserErrorTypeMapper;
import com.sazare.mapper.UserMapper;
import com.sazare.service.DictionaryCacheService;
import com.sazare.service.ai.AiQuestionPrompt;
import com.sazare.service.ReviewService;
import com.sazare.service.ai.AiReviewQuestionClient;
import com.sazare.service.ai.AiReviewScoringClient;
import com.sazare.service.ai.prompt.AiReviewQuestionPromptBuilder;
import com.sazare.service.ai.prompt.AiReviewScoringPromptBuilder;
import com.sazare.service.ai.validation.AiErrorAnalysisValidator;
import com.sazare.service.ai.validation.ReviewAiResponseValidator;
import com.sazare.service.review.ReviewDerivedQuestionService;
import com.sazare.service.review.ExpressionReviewCardCreator;
import com.sazare.service.review.FsrsScheduler;
import com.sazare.service.review.ReviewAnswerScorer;
import com.sazare.service.review.ReviewAttemptService;
import com.sazare.service.review.ReviewCardScheduleService;
import com.sazare.service.review.ReviewCycleStateService;
import com.sazare.service.review.ReviewDerivedQuestionGenerator;
import com.sazare.service.review.ReviewEntityLoader;
import com.sazare.service.review.ReviewPracticeErrorRecorder;
import com.sazare.service.review.ReviewSubmissionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ReviewServiceImplTest {

    @ParameterizedTest
    @CsvSource({"6,1,7", "8,2,11", "10,3,16", "10,4,20"})
    void detailReturnsBaseAndCalculatedTargetWithoutUpdatingDatabase(int base, int failures, int target) {
        stubLocalUser();
        when(cardMapper.selectByIdAndUserId(1L, 1L))
                .thenReturn(card("ACTIVE", LocalDateTime.now().plusDays(1)));
        when(userErrorTypeMapper.selectActiveByIdAndUserId(2L, 1L)).thenReturn(userErrorType());
        when(errorTypeMapper.selectEnabledLeafById(3L)).thenReturn(errorType());
        when(cycleMapper.selectLatestByCardId(1L)).thenReturn(cycle(3, base, failures));
        when(cycleQuestionMapper.selectProgress(eq(20L), any())).thenReturn(progress(1, 0, 1, 0, 1, 0, 0));

        var detail = service.getReviewCard(1L, false);

        assertThat(detail.progress().baseTargetSuccessCount()).isEqualTo(base);
        assertThat(detail.progress().targetSuccessCount()).isEqualTo(target);
        assertThat(detail.progress().extraTargetSuccessCount()).isEqualTo(target - base);
        assertThat(detail.schedulingAlgorithm()).isEqualTo("FSRS6");
        assertThat(detail.fsrsStability()).isNull();
        verify(cardMapper, never()).updateMemoryState(anyLong(), org.mockito.ArgumentMatchers.anyDouble(),
                org.mockito.ArgumentMatchers.anyDouble());
    }

    @ParameterizedTest
    @CsvSource({"6,false", "7,true"})
    void masteryUsesDynamicTargetAfterPreviousFailure(int successes, boolean mastered) {
        stubReadyAttempt("RETRY", "DERIVED", successes, 6);
        when(cycleMapper.selectCurrentByCardId(1L)).thenReturn(cycle(successes, 6, 1));
        when(scoringClient.scoreAnswer(any())).thenReturn("""
                {"review":{"quality":4,"targetErrorResolved":true,"feedback":"目标错误已解决。","scores":{"grammarVocabularyScore":88,"naturalFluencyScore":86,"scenarioAdaptationScore":90,"informationCompletenessScore":92},"errorAnalysis":[]}}
                """);
        when(cycleQuestionMapper.selectProgress(eq(20L), any())).thenReturn(progress(1, 1, 0, 0, 0, 1, 0));

        var result = service.submitReviewAttempt(1L, new ReviewAttemptRequest(30L, "電車に間に合いました"));

        assertThat(result.cardStatus()).isEqualTo(mastered ? "MASTERED" : "ACTIVE");
        assertThat(result.progress().targetSuccessCount()).isEqualTo(7);
        assertThat(result.progress().baseTargetSuccessCount()).isEqualTo(6);
        verify(cycleMapper).updateProgress(eq(20L), eq(6), eq(successes + 1), eq(1), any(), any());
        verify(attemptMapper).insertAttempt(argThat(attempt -> attempt.getFsrsRating() == 3
                && attempt.getFsrsStabilityAfter() != null && attempt.getFsrsDifficultyAfter() != null));
    }

    @Test
    void passedAttemptShouldReturnExpressionVariantsWithoutChangingScore() {
        stubReadyAttempt("RETRY", "ORIGINAL", 0, 6);
        when(scoringClient.scoreAnswer(any())).thenReturn("""
                {"review":{"quality":4,"targetErrorResolved":true,"feedback":"目标错误已解决。","scores":{"grammarVocabularyScore":88,"naturalFluencyScore":86,"scenarioAdaptationScore":90,"informationCompletenessScore":92},"errorAnalysis":[],"expressionVariants":{"answerNatural":true,"answerPoliteness":"POLITE","questionPoliteness":"POLITE","questionAudience":"同事","alternatives":[{"expression":"なんとか電車に乗れました","note":"强调费了一番功夫才赶上。"}],"politenessLevels":[{"politeness":"CASUAL","expression":"電車に間に合ったよ","audience":"朋友","contextText":"和朋友聊天。"}]}}}
                """);
        when(cycleQuestionMapper.selectProgress(eq(20L), any())).thenReturn(progress(1, 1, 0, 0, 0, 1, 0));

        var result = service.submitReviewAttempt(1L, new ReviewAttemptRequest(30L, "電車に間に合いました"));

        assertThat(result.totalScore()).isEqualByComparingTo("89");
        assertThat(result.expressionVariants().answerNatural()).isTrue();
        assertThat(result.expressionVariants().politenessLevels()).extracting("expression", "current")
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("電車に間に合ったよ", false),
                        org.assertj.core.groups.Tuple.tuple("なんとか電車に乗れました", true));
    }

    @Test
    void failedAttemptRaisesEffectiveTargetWithoutPersistingItAsBase() {
        stubReadyAttempt("RETRY", "ORIGINAL", 0, 6);
        when(scoringClient.scoreAnswer(any())).thenReturn("""
                {"review":{"quality":2,"targetErrorResolved":false,"feedback":"目标错误仍存在。","scores":{"grammarVocabularyScore":80,"naturalFluencyScore":70,"scenarioAdaptationScore":90,"informationCompletenessScore":81},"errorAnalysis":[]}}
                """);
        when(cycleQuestionMapper.selectProgress(eq(20L), any())).thenReturn(progress(1, 0, 1, 0, 1, 0, 0));

        var result = service.submitReviewAttempt(1L, new ReviewAttemptRequest(30L, "電車を間に合いました"));

        assertThat(result.progress().baseTargetSuccessCount()).isEqualTo(6);
        assertThat(result.progress().targetSuccessCount()).isEqualTo(7);
        verify(cycleMapper).updateProgress(eq(20L), eq(6), eq(0), eq(1), any(), any());
    }

    @Test
    void alreadyPassedQuestionAfterAiCallCannotBeSubmittedAgain() {
        stubReadyAttempt("RETRY", "ORIGINAL", 0, 6);
        when(scoringClient.scoreAnswer(any())).thenAnswer(invocation -> {
            when(cycleQuestionMapper.selectByIdAndCycleId(30L, 20L))
                    .thenReturn(cycleQuestion("PASSED", "ORIGINAL", 1));
            return """
                    {"review":{"quality":4,"targetErrorResolved":true,"feedback":"目标错误已解决。","scores":{"grammarVocabularyScore":88,"naturalFluencyScore":86,"scenarioAdaptationScore":90,"informationCompletenessScore":92},"errorAnalysis":[]}}
                    """;
        });

        assertThatThrownBy(() -> service.submitReviewAttempt(1L,
                new ReviewAttemptRequest(30L, "電車に間に合いました"))).isInstanceOf(BusinessException.class);
        verify(userAnswerMapper, never()).insertUserAnswer(any());
        verify(attemptMapper, never()).insertAttempt(any());
    }

    @ParameterizedTest
    @CsvSource({"LOW,6", "MEDIUM,8", "HIGH,10"})
    void chatImportAddsMultipleQuestionsAndOneFailureWithoutAnswer(String severity, int target) {
        when(userErrorTypeMapper.selectActiveByIdAndUserId(2L, 1L)).thenReturn(userErrorType());
        when(questionMapper.selectActiveQuestionById(anyLong())).thenReturn(question());
        when(cardMapper.selectForUpdateByUserErrorTypeId(2L)).thenReturn(card("ACTIVE", LocalDateTime.now()));
        when(cycleMapper.selectCurrentForUpdateByCardId(1L)).thenReturn(cycle(2, 4, 1));
        when(cycleQuestionMapper.selectByCycleIdAndQuestionId(20L, 100L))
                .thenReturn(cycleQuestion("RETRY", "ORIGINAL", 1));
        service.recordChatImportErrors(1L, List.of(100L, 101L), 2L, severity, LocalDateTime.now());
        verify(cycleMapper).updateProgress(eq(20L), eq(target), eq(2), eq(2), any(), any());
        verify(attemptMapper).insertAttempt(argThat(event -> event.getUserAnswerId() == null
                && "CHAT_IMPORT".equals(event.getAttemptSource()) && "FAIL".equals(event.getResult())));
        verify(cycleQuestionMapper).insertQuestionIfAbsent(argThat(q -> q.getQuestionId().equals(101L)
                && q.getReviewCycleId().equals(20L) && "RETRY".equals(q.getReviewStatus())));
        org.mockito.Mockito.verifyNoInteractions(userAnswerMapper);
        verify(cardMapper, never()).selectConfirmedSeverities(any(), any(), any());
    }

    @ParameterizedTest
    @CsvSource({"NEW,0,1", "MASTERED,1,2"})
    void chatImportCreatesOrReactivatesCycle(String state, int failures, int cycleNo) {
        when(userErrorTypeMapper.selectActiveByIdAndUserId(2L, 1L)).thenReturn(userErrorType());
        when(questionMapper.selectActiveQuestionById(100L)).thenReturn(question());
        ReviewCard card = card("MASTERED", null);
        if ("NEW".equals(state)) {
            when(cardMapper.selectForUpdateByUserErrorTypeId(2L)).thenReturn(null, card);
            when(cardMapper.insertCardIfAbsent(any())).thenReturn(1);
        } else {
            when(cardMapper.selectForUpdateByUserErrorTypeId(2L)).thenReturn(card);
        }
        when(cycleMapper.selectMaxCycleNo(1L)).thenReturn(1);
        when(cycleMapper.selectCurrentForUpdateByCardId(1L)).thenReturn(cycle(0, 4, failures));
        service.recordChatImportErrors(1L, List.of(100L), 2L, "MEDIUM", LocalDateTime.now());
        verify(cycleMapper).insertCycle(argThat(c -> c.getCycleNo() == cycleNo
                && c.getFailedReviewCount() == failures && c.getTargetSuccessCount() == 8));
        verify(cardMapper).updateSchedule(eq(1L), eq("ACTIVE"), any(), eq(0), eq(1), eq(1), any(), any(), eq(null), any());
        verify(attemptMapper).insertAttempt(argThat(event -> event.getUserAnswerId() == null));
    }

    private ReviewCardMapper cardMapper;
    private ReviewCycleMapper cycleMapper;
    private ReviewCycleQuestionMapper cycleQuestionMapper;
    private ReviewAttemptMapper attemptMapper;
    private UserMapper userMapper;
    private UserErrorTypeMapper userErrorTypeMapper;
    private ErrorTypeMapper errorTypeMapper;
    private DictionaryCacheService dictionaryCacheService;
    private QuestionMapper questionMapper;
    private QuestionAnswerMapper answerMapper;
    private QuestionTagMapper questionTagMapper;
    private TagMapper tagMapper;
    private UserAnswerMapper userAnswerMapper;
    private AiReviewScoringClient scoringClient;
    private AiReviewQuestionClient questionClient;
    private PlatformTransactionManager transactionManager;
    private ReviewServiceImpl service;

    @BeforeEach
    void setUp() {
        cardMapper = mock(ReviewCardMapper.class);
        cycleMapper = mock(ReviewCycleMapper.class);
        cycleQuestionMapper = mock(ReviewCycleQuestionMapper.class);
        attemptMapper = mock(ReviewAttemptMapper.class);
        userMapper = mock(UserMapper.class);
        userErrorTypeMapper = mock(UserErrorTypeMapper.class);
        errorTypeMapper = mock(ErrorTypeMapper.class);
        dictionaryCacheService = mock(DictionaryCacheService.class);
        questionMapper = mock(QuestionMapper.class);
        answerMapper = mock(QuestionAnswerMapper.class);
        questionTagMapper = mock(QuestionTagMapper.class);
        tagMapper = mock(TagMapper.class);
        userAnswerMapper = mock(UserAnswerMapper.class);
        scoringClient = mock(AiReviewScoringClient.class);
        questionClient = mock(AiReviewQuestionClient.class);
        transactionManager = mock(PlatformTransactionManager.class);
        when(transactionManager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));

        ObjectMapper objectMapper = new ObjectMapper();
        AiErrorAnalysisValidator errorValidator = new AiErrorAnalysisValidator();
        ReviewAiResponseValidator responseValidator = new ReviewAiResponseValidator(objectMapper, errorValidator);
        ReviewDerivedQuestionService derivedQuestionService = new ReviewDerivedQuestionService(
                cycleQuestionMapper,
                questionMapper,
                answerMapper,
                questionTagMapper,
                dictionaryCacheService,
                new AiReviewQuestionPromptBuilder(objectMapper),
                questionClient,
                responseValidator
        );
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        ReviewEntityLoader entityLoader = new ReviewEntityLoader(
                userMapper, cardMapper, cycleMapper, userErrorTypeMapper, errorTypeMapper, questionMapper, answerMapper);
        ReviewCycleStateService cycleStateService = new ReviewCycleStateService(cycleQuestionMapper);
        ReviewCardScheduleService cardScheduleService =
                new ReviewCardScheduleService(new FsrsScheduler(), cardMapper, attemptMapper);
        ReviewDerivedQuestionGenerator derivedQuestionGenerator = new ReviewDerivedQuestionGenerator(
                derivedQuestionService, entityLoader, cycleStateService, transactionTemplate);
        ReviewAttemptService attemptService = new ReviewAttemptService(
                entityLoader,
                cycleMapper,
                cycleQuestionMapper,
                userAnswerMapper,
                new ReviewAnswerScorer(
                        dictionaryCacheService,
                        new AiReviewScoringPromptBuilder(objectMapper),
                        scoringClient,
                        responseValidator
                ),
                cycleStateService,
                cardScheduleService,
                new ReviewSubmissionService(Clock.systemUTC()),
                transactionTemplate
        );
        service = new ReviewServiceImpl(
                cardMapper, cycleMapper, attemptMapper, userErrorTypeMapper, tagMapper,
                entityLoader,
                cycleStateService,
                attemptService,
                derivedQuestionGenerator,
                new ReviewPracticeErrorRecorder(
                        cardMapper, cycleMapper, cycleQuestionMapper, attemptMapper, userErrorTypeMapper,
                        entityLoader, cardScheduleService),
                new ExpressionReviewCardCreator(cardMapper, cycleMapper, cycleQuestionMapper)
        );
    }

    @Test
    void getReviewCardShouldIncludeAllFormalReviewAttemptsInMapperOrder() {
        stubLocalUser();
        ReviewCard card = card("MASTERED", null);
        card.setMasteredAt(LocalDateTime.of(2026, 8, 16, 12, 0));
        when(cardMapper.selectByIdAndUserId(1L, 1L)).thenReturn(card);
        when(userErrorTypeMapper.selectActiveByIdAndUserId(2L, 1L)).thenReturn(userErrorType());
        when(errorTypeMapper.selectEnabledLeafById(3L)).thenReturn(errorType());
        when(attemptMapper.selectReviewHistory(1L, 1L)).thenReturn(List.of(
                reviewHistoryRow(12L, 2, "DERIVED", "我赶上了公交车。", "バスに間に合いました。",
                        "バスに間に合うことができました。",
                        "PASS", "91.50", 4, LocalDateTime.of(2026, 8, 16, 11, 30)),
                reviewHistoryRow(11L, 1, "ORIGINAL", "我赶上了电车。", "電車に間に合いました。",
                        "電車を間に合いました。",
                        "FAIL", "78.25", 2, LocalDateTime.of(2026, 8, 15, 9, 0))
        ));

        var result = service.getReviewCard(1L, false);

        assertThat(result.reviewAttempts()).hasSize(2);
        assertThat(result.reviewAttempts().getFirst().id()).isEqualTo(12L);
        assertThat(result.reviewAttempts().getFirst().cycleNo()).isEqualTo(2);
        assertThat(result.reviewAttempts().getFirst().questionRole()).isEqualTo("DERIVED");
        assertThat(result.reviewAttempts().getFirst().referenceAnswer())
                .isEqualTo("バスに間に合いました。");
        assertThat(result.reviewAttempts().getFirst().totalScore()).isEqualByComparingTo("91.50");
        assertThat(result.reviewAttempts().getLast().result()).isEqualTo("FAIL");
    }

    @Test
    void deleteReviewCardShouldLogicalDeleteCardAndArchiveReviewFocus() {
        stubLocalUser();
        ReviewCard card = card("ACTIVE", LocalDateTime.now().plusDays(1));
        when(cardMapper.selectForUpdateByIdAndUserId(1L, 1L)).thenReturn(card);
        when(cardMapper.logicalDelete(eq(1L), eq(1L), any(LocalDateTime.class))).thenReturn(1);
        when(userErrorTypeMapper.archiveByIdAndUserId(eq(2L), eq(1L), any(LocalDateTime.class)))
                .thenReturn(1);

        service.deleteReviewCard(1L);

        verify(cardMapper).logicalDelete(eq(1L), eq(1L), any(LocalDateTime.class));
        verify(userErrorTypeMapper).archiveByIdAndUserId(eq(2L), eq(1L), any(LocalDateTime.class));
    }

    @Test
    void deleteReviewCardShouldRejectMissingOrDeletedCard() {
        stubLocalUser();

        assertThatThrownBy(() -> service.deleteReviewCard(99L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("复习卡片不存在或已删除");

        verify(cardMapper, never()).logicalDelete(anyLong(), anyLong(), any(LocalDateTime.class));
        verify(userErrorTypeMapper, never())
                .archiveByIdAndUserId(anyLong(), anyLong(), any(LocalDateTime.class));
    }

    @Test
    void deleteReviewCardShouldFailWhenReviewFocusCannotBeArchived() {
        stubLocalUser();
        ReviewCard card = card("ACTIVE", LocalDateTime.now().plusDays(1));
        when(cardMapper.selectForUpdateByIdAndUserId(1L, 1L)).thenReturn(card);
        when(cardMapper.logicalDelete(eq(1L), eq(1L), any(LocalDateTime.class))).thenReturn(1);

        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        TransactionStatus transactionStatus = mock(TransactionStatus.class);
        when(transactionManager.getTransaction(any())).thenReturn(transactionStatus);
        ProxyFactory proxyFactory = new ProxyFactory(service);
        proxyFactory.addAdvice(new TransactionInterceptor(
                transactionManager,
                new AnnotationTransactionAttributeSource()
        ));
        ReviewService transactionalService = (ReviewService) proxyFactory.getProxy();

        assertThatThrownBy(() -> transactionalService.deleteReviewCard(1L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("复习卡片不存在或已删除");

        verify(transactionManager).rollback(transactionStatus);
        verify(transactionManager, never()).commit(transactionStatus);
    }

    @Test
    void getReviewCardShouldReturnEmptyReviewHistory() {
        stubLocalUser();
        ReviewCard card = card("ACTIVE", LocalDateTime.now().plusDays(1));
        when(cardMapper.selectByIdAndUserId(1L, 1L)).thenReturn(card);
        when(userErrorTypeMapper.selectActiveByIdAndUserId(2L, 1L)).thenReturn(userErrorType());
        when(errorTypeMapper.selectEnabledLeafById(3L)).thenReturn(errorType());
        when(attemptMapper.selectReviewHistory(1L, 1L)).thenReturn(List.of());

        var result = service.getReviewCard(1L, false);

        assertThat(result.reviewAttempts()).isEmpty();
    }

    @Test
    void getReviewCardShouldNotLoadHistoryForCardOutsideCurrentUser() {
        stubLocalUser();
        when(cardMapper.selectByIdAndUserId(99L, 1L)).thenReturn(null);

        assertThatThrownBy(() -> service.getReviewCard(99L, false))
                .isInstanceOf(BusinessException.class);

        verify(attemptMapper, never()).selectReviewHistory(anyLong(), anyLong());
    }

    @Test
    void submitShouldRejectCardBeforeDue() {
        stubLocalUser();
        ReviewCard card = card("ACTIVE", LocalDateTime.now().plusHours(1));
        when(cardMapper.selectByIdAndUserId(1L, 1L)).thenReturn(card);

        assertThatThrownBy(() -> service.submitReviewAttempt(1L, new ReviewAttemptRequest(30L, "答案")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("尚未到期");

        verify(cycleMapper, never()).selectCurrentByCardId(any());
    }

    @Test
    void earlyReviewShouldAllowWaitingCardAndScheduleFromActualDate() {
        ReviewCard card = stubReadyAttempt("RETRY", "ORIGINAL", 0, 4);
        card.setDueAt(LocalDateTime.now().plusDays(10));
        when(scoringClient.scoreAnswer(any())).thenReturn("""
                {"review":{"quality":4,"targetErrorResolved":true,"feedback":"目标错误已解决。","scores":{"grammarVocabularyScore":88,"naturalFluencyScore":86,"scenarioAdaptationScore":90,"informationCompletenessScore":92},"errorAnalysis":[]}}
                """);
        when(cycleQuestionMapper.selectProgress(eq(20L), any()))
                .thenReturn(progress(2, 1, 0, 1, 1, 0, 0));

        var result = service.submitReviewAttempt(
                1L, new ReviewAttemptRequest(30L, "電車に間に合いました", true, null));

        ArgumentCaptor<LocalDateTime> dueAtCaptor = ArgumentCaptor.forClass(LocalDateTime.class);
        ArgumentCaptor<LocalDateTime> reviewedAtCaptor = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(cardMapper).updateSchedule(
                eq(1L), eq("ACTIVE"), any(), eq(1), eq(1), eq(0), dueAtCaptor.capture(),
                reviewedAtCaptor.capture(), eq(null), any());
        assertThat(dueAtCaptor.getValue())
                .isEqualTo(reviewedAtCaptor.getValue().toLocalDate().plusDays(1).atTime(7, 0));
        assertThat(result.progress().netSuccessCount()).isEqualTo(1);
    }

    @Test
    void submitShouldRequireLatestRetryQuestion() {
        stubLocalUser();
        ReviewCard card = card("ACTIVE", LocalDateTime.now().minusMinutes(1));
        ReviewCycle cycle = cycle(0, 4);
        ReviewCycleQuestion requested = cycleQuestion("PENDING", "ORIGINAL", 0);
        ReviewCycleQuestion retry = cycleQuestion("RETRY", "ORIGINAL", 1);
        retry.setId(31L);
        when(cardMapper.selectByIdAndUserId(1L, 1L)).thenReturn(card);
        when(cycleMapper.selectCurrentByCardId(1L)).thenReturn(cycle);
        when(cycleQuestionMapper.selectByIdAndCycleId(30L, 20L)).thenReturn(requested);
        when(cycleQuestionMapper.selectLatestRetry(20L)).thenReturn(retry);

        assertThatThrownBy(() -> service.submitReviewAttempt(1L, new ReviewAttemptRequest(30L, "答案")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("最近答错");
    }

    @Test
    void resentSubmissionShouldReturnFirstResultAfterCardIsNoLongerDue() {
        ReviewCard card = stubReadyAttempt("RETRY", "ORIGINAL", 0, 6);
        when(scoringClient.scoreAnswer(any())).thenReturn("""
                {"review":{"quality":2,"targetErrorResolved":false,"feedback":"目标错误仍存在。","scores":{"grammarVocabularyScore":80,"naturalFluencyScore":70,"scenarioAdaptationScore":90,"informationCompletenessScore":81},"errorAnalysis":[]}}
                """);
        when(cycleQuestionMapper.selectProgress(eq(20L), any())).thenReturn(progress(1, 0, 1, 0, 1, 0, 0));
        ReviewAttemptRequest request = new ReviewAttemptRequest(30L, "電車を間に合いました", false, "submission-1");

        var first = service.submitReviewAttempt(1L, request);
        card.setDueAt(first.nextDueAt());
        var resent = service.submitReviewAttempt(1L, request);

        assertThat(resent).isEqualTo(first);
        verify(scoringClient).scoreAnswer(any());
        verify(attemptMapper).insertAttempt(any());
    }

    @Test
    void scoringFailureShouldNotSaveAnswerOrAttempt() {
        stubReadyAttempt("RETRY", "ORIGINAL", 0, 4);
        when(scoringClient.scoreAnswer(any())).thenThrow(new BusinessException(
                com.sazare.exception.ErrorCode.BUSINESS_ERROR, "评分失败"));

        assertThatThrownBy(() -> service.submitReviewAttempt(
                1L, new ReviewAttemptRequest(30L, "電車に間に合いました")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("评分失败");

        verify(userAnswerMapper, never()).insertUserAnswer(any());
        verify(userAnswerMapper, never()).updateReviewed(
                anyLong(), anyInt(), anyInt(), anyInt(), anyInt(),
                any(BigDecimal.class), anyString(), any(LocalDateTime.class));
        verify(cycleQuestionMapper, never()).markAttempt(
                anyLong(), anyString(), anyInt(), anyInt(),
                any(LocalDateTime.class), any(LocalDateTime.class), any(LocalDateTime.class));
        verify(attemptMapper, never()).insertAttempt(any());
    }

    @Test
    void failedReviewShouldResetQuestionAndScheduleNextDay() {
        ReviewCard card = stubReadyAttempt("RETRY", "ORIGINAL", 0, 4);
        when(scoringClient.scoreAnswer(any())).thenReturn("""
                {"review":{"quality":2,"targetErrorResolved":false,"feedback":"目标错误仍存在。","scores":{"grammarVocabularyScore":80,"naturalFluencyScore":70,"scenarioAdaptationScore":90,"informationCompletenessScore":81},"errorAnalysis":[]}}
                """);
        when(cycleQuestionMapper.selectProgress(eq(20L), any())).thenReturn(progress(1, 0, 1, 0, 1, 0, 0));

        var result = service.submitReviewAttempt(1L, new ReviewAttemptRequest(30L, "電車を間に合いました"));

        assertThat(result.result()).isEqualTo("FAIL");
        assertThat(result.progress().failedReviewCount()).isEqualTo(1);
        assertThat(result.progress().netSuccessCount()).isEqualTo(-1);
        assertThat(result.totalScore()).isEqualByComparingTo("80.25");
        assertThat(result.scores().informationCompletenessScore()).isEqualTo(81);
        verify(userAnswerMapper).updateReviewed(
                eq(40L), eq(80), eq(70), eq(90), eq(81), eq(new BigDecimal("80.25")),
                eq("目标错误仍存在。"), any());
        verify(cycleQuestionMapper).markAttempt(eq(30L), eq("RETRY"), eq(1), eq(2), any(), eq(null), any());
        ArgumentCaptor<BigDecimal> easeCaptor = ArgumentCaptor.forClass(BigDecimal.class);
        ArgumentCaptor<LocalDateTime> dueAtCaptor = ArgumentCaptor.forClass(LocalDateTime.class);
        ArgumentCaptor<LocalDateTime> reviewedAtCaptor = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(cardMapper).updateSchedule(
                eq(1L), eq("ACTIVE"), easeCaptor.capture(), eq(0), eq(1), eq(1), dueAtCaptor.capture(),
                reviewedAtCaptor.capture(), eq(null), any());
        assertThat(easeCaptor.getValue()).isEqualByComparingTo("2.5000");
        assertThat(dueAtCaptor.getValue())
                .isEqualTo(reviewedAtCaptor.getValue().toLocalDate().plusDays(1).atTime(7, 0));
        assertThat(result.nextDueAt()).isEqualTo(dueAtCaptor.getValue());
        InOrder order = inOrder(scoringClient, transactionManager, userAnswerMapper);
        order.verify(scoringClient).scoreAnswer(any());
        order.verify(transactionManager).getTransaction(any());
        order.verify(userAnswerMapper).insertUserAnswer(any());
    }

    @Test
    void passingFinalDerivedQuestionShouldCompleteCycleAndMasterCard() {
        stubReadyAttempt("RETRY", "DERIVED", 3, 4);
        when(scoringClient.scoreAnswer(any())).thenReturn("""
                {"review":{"quality":4,"targetErrorResolved":true,"feedback":"目标错误已解决。","scores":{"grammarVocabularyScore":88,"naturalFluencyScore":86,"scenarioAdaptationScore":90,"informationCompletenessScore":92},"errorAnalysis":[]}}
                """);
        when(cycleQuestionMapper.selectProgress(eq(20L), any())).thenReturn(progress(1, 1, 0, 0, 0, 1, 1));

        var result = service.submitReviewAttempt(1L, new ReviewAttemptRequest(30L, "電車に間に合いました"));

        assertThat(result.cardStatus()).isEqualTo("MASTERED");
        assertThat(result.nextDueAt()).isNull();
        verify(cycleMapper).completeCycle(eq(20L), any());
        verify(cardMapper).updateSchedule(
                eq(1L), eq("MASTERED"), any(), eq(1), eq(1), eq(0), eq(null), any(), any(), any());
    }

    @Test
    void fourPassedOriginalQuestionsShouldCompleteWithoutDerivedQuestion() {
        stubReadyAttempt("RETRY", "ORIGINAL", 3, 4);
        when(scoringClient.scoreAnswer(any())).thenReturn("""
                {"review":{"quality":4,"targetErrorResolved":true,"feedback":"目标错误已解决。","scores":{"grammarVocabularyScore":88,"naturalFluencyScore":86,"scenarioAdaptationScore":90,"informationCompletenessScore":92},"errorAnalysis":[]}}
                """);
        when(cycleQuestionMapper.selectProgress(eq(20L), any()))
                .thenReturn(progress(4, 4, 0, 0, 0, 0, 0));

        var result = service.submitReviewAttempt(
                1L, new ReviewAttemptRequest(30L, "電車に間に合いました"));

        assertThat(result.cardStatus()).isEqualTo("MASTERED");
        assertThat(result.progress().netSuccessCount()).isEqualTo(4);
        verify(questionClient, never()).generateQuestion(any(), any(), any());
    }

    @Test
    void failureShouldRequireAdditionalSuccessBeforeMastery() {
        stubReadyAttempt("RETRY", "DERIVED", 4, 4);
        when(cycleMapper.selectCurrentByCardId(1L)).thenReturn(cycle(4, 4, 1));
        when(scoringClient.scoreAnswer(any())).thenReturn("""
                {"review":{"quality":4,"targetErrorResolved":true,"feedback":"目标错误已解决。","scores":{"grammarVocabularyScore":88,"naturalFluencyScore":86,"scenarioAdaptationScore":90,"informationCompletenessScore":92},"errorAnalysis":[]}}
                """);
        when(cycleQuestionMapper.selectProgress(eq(20L), any()))
                .thenReturn(progress(1, 1, 0, 0, 0, 1, 0));

        var result = service.submitReviewAttempt(
                1L, new ReviewAttemptRequest(30L, "電車に間に合いました"));

        assertThat(result.progress().successfulReviewCount()).isEqualTo(5);
        assertThat(result.progress().failedReviewCount()).isEqualTo(1);
        assertThat(result.progress().netSuccessCount()).isEqualTo(4);
        assertThat(result.cardStatus()).isEqualTo("MASTERED");
    }

    @Test
    void passedAttemptShouldReturnPendingWithoutWaitingForDerivedQuestion() {
        stubReadyAttempt("RETRY", "ORIGINAL", 0, 4);
        when(scoringClient.scoreAnswer(any())).thenReturn("""
                {"review":{"quality":4,"targetErrorResolved":true,"feedback":"目标错误已解决。","scores":{"grammarVocabularyScore":88,"naturalFluencyScore":86,"scenarioAdaptationScore":90,"informationCompletenessScore":92},"errorAnalysis":[]}}
                """);
        when(cycleQuestionMapper.selectProgress(eq(20L), any())).thenReturn(progress(1, 1, 0, 0, 0, 0, 0));

        var result = service.submitReviewAttempt(1L, new ReviewAttemptRequest(30L, "電車に間に合いました"));

        assertThat(result.derivedGenerationStatus()).isEqualTo("PENDING");
        verify(questionClient, never()).generateQuestion(any(), any(), any());
        verify(attemptMapper).insertAttempt(any());
        verify(userAnswerMapper).updateReviewed(
                eq(40L), eq(88), eq(86), eq(90), eq(92), eq(new BigDecimal("89.00")),
                eq("目标错误已解决。"), any());
    }

    @Test
    void masteredPracticeFailureShouldCreateNextCycle() {
        ReviewCard card = card("MASTERED", null);
        card.setMasteredAt(LocalDateTime.now().minusDays(1));
        when(userErrorTypeMapper.selectActiveByIdAndUserId(2L, 1L)).thenReturn(userErrorType());
        when(questionMapper.selectActiveQuestionById(100L)).thenReturn(question());
        when(cardMapper.selectForUpdateByUserErrorTypeId(2L)).thenReturn(card);
        when(attemptMapper.existsByCardIdAndUserAnswerId(1L, 50L)).thenReturn(false);
        when(cycleMapper.selectMaxCycleNo(1L)).thenReturn(1);

        LocalDateTime occurredAt = LocalDateTime.of(2026, 8, 31, 0, 0);
        service.recordPracticeError(1L, 50L, 100L, 2L, occurredAt);

        ArgumentCaptor<ReviewCycle> cycleCaptor = ArgumentCaptor.forClass(ReviewCycle.class);
        verify(cycleMapper).insertCycle(cycleCaptor.capture());
        assertThat(cycleCaptor.getValue().getCycleNo()).isEqualTo(2);
        assertThat(cycleCaptor.getValue().getFailedReviewCount()).isEqualTo(1);
        ArgumentCaptor<LocalDateTime> dueAtCaptor = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(cardMapper).updateSchedule(
                eq(1L), eq("ACTIVE"), any(), eq(0), eq(1), eq(1), dueAtCaptor.capture(), any(), eq(null), any());
        assertThat(dueAtCaptor.getValue()).isEqualTo(LocalDateTime.of(2026, 9, 1, 7, 0));
    }

    @ParameterizedTest
    @CsvSource({"LOW,6", "MEDIUM,8", "HIGH,10"})
    void activePracticeFailureShouldIncrementCycleFailureCountOnce(String severity, int target) {
        when(cardMapper.selectConfirmedSeverities(1L, 50L, 2L)).thenReturn(List.of(severity));
        ReviewCard card = card("ACTIVE", LocalDateTime.now().plusDays(3));
        ReviewCycle cycle = cycle(2, 4, 1);
        ReviewCycleQuestion cycleQuestion = cycleQuestion("PASSED", "ORIGINAL", 1);
        when(userErrorTypeMapper.selectActiveByIdAndUserId(2L, 1L)).thenReturn(userErrorType());
        when(questionMapper.selectActiveQuestionById(100L)).thenReturn(question());
        when(cardMapper.selectForUpdateByUserErrorTypeId(2L)).thenReturn(card);
        when(attemptMapper.existsByCardIdAndUserAnswerId(1L, 50L)).thenReturn(false);
        when(cycleMapper.selectCurrentForUpdateByCardId(1L)).thenReturn(cycle);
        when(cycleQuestionMapper.selectByCycleIdAndQuestionId(20L, 100L)).thenReturn(cycleQuestion);
        when(cycleQuestionMapper.selectProgress(eq(20L), any()))
                .thenReturn(progress(1, 0, 1, 0, 1, 0, 0));

        service.recordPracticeError(
                1L, 50L, 100L, 2L, LocalDateTime.of(2026, 8, 6, 18, 30));

        verify(cycleMapper).updateProgress(eq(20L), eq(target), eq(2), eq(2), any(), any());
    }

    @Test
    void recordPracticeErrorsShouldAttachNewQuestionWhenAnswerEventAlreadyExists() {
        ReviewCard card = card("ACTIVE", LocalDateTime.now().plusDays(3));
        ReviewCycle cycle = cycle(1, 4, 0);
        when(userErrorTypeMapper.selectActiveByIdAndUserId(2L, 1L)).thenReturn(userErrorType());
        when(questionMapper.selectActiveQuestionById(101L)).thenReturn(question());
        when(cardMapper.selectForUpdateByUserErrorTypeId(2L)).thenReturn(card);
        when(attemptMapper.existsByCardIdAndUserAnswerId(1L, 50L)).thenReturn(true);
        when(cycleMapper.selectCurrentForUpdateByCardId(1L)).thenReturn(cycle);
        when(cycleQuestionMapper.insertQuestionIfAbsent(any())).thenReturn(1);

        LocalDateTime occurredAt = LocalDateTime.of(2026, 9, 2, 12, 0);
        service.recordPracticeErrors(1L, 50L, List.of(101L), 2L, occurredAt);

        verify(cycleQuestionMapper).insertQuestionIfAbsent(argThat(question ->
                question.getReviewCycleId().equals(20L)
                        && question.getQuestionId().equals(101L)
                        && "RETRY".equals(question.getReviewStatus())
        ));
        verify(cycleMapper).updateProgress(20L, 8, 1, 0, occurredAt, occurredAt);
    }

    @ParameterizedTest
    @CsvSource({"LOW,6", "MEDIUM,8", "HIGH,10"})
    void firstPracticeFailureShouldCreateCardCycleAndSingleLapse(String severity, int target) {
        when(cardMapper.selectConfirmedSeverities(1L, 50L, 2L)).thenReturn(List.of(severity));
        when(userErrorTypeMapper.selectActiveByIdAndUserId(2L, 1L)).thenReturn(userErrorType());
        when(questionMapper.selectActiveQuestionById(100L)).thenReturn(question());
        AtomicReference<ReviewCard> insertedCard = new AtomicReference<>();
        when(cardMapper.selectForUpdateByUserErrorTypeId(2L))
                .thenReturn(null)
                .thenAnswer(invocation -> insertedCard.get());
        when(cardMapper.insertCardIfAbsent(any())).thenAnswer(invocation -> {
            ReviewCard card = invocation.getArgument(0);
            card.setId(1L);
            insertedCard.set(card);
            return 1;
        });
        when(cycleMapper.insertCycle(any())).thenAnswer(invocation -> {
            ReviewCycle cycle = invocation.getArgument(0);
            cycle.setId(20L);
            return 1;
        });
        when(cycleQuestionMapper.insertQuestion(any())).thenAnswer(invocation -> {
            ReviewCycleQuestion question = invocation.getArgument(0);
            question.setId(30L);
            return 1;
        });

        LocalDateTime occurredAt = LocalDateTime.of(2026, 12, 31, 23, 59);
        service.recordPracticeError(1L, 50L, 100L, 2L, occurredAt);

        assertThat(insertedCard.get().getDueAt()).isEqualTo(LocalDateTime.of(2027, 1, 1, 7, 0));
        assertThat(insertedCard.get().getDeleted()).isFalse();
        ArgumentCaptor<ReviewCycle> cycleCaptor = ArgumentCaptor.forClass(ReviewCycle.class);
        verify(cycleMapper).insertCycle(cycleCaptor.capture());
        assertThat(cycleCaptor.getValue().getFailedReviewCount()).isZero();
        assertThat(cycleCaptor.getValue().getTargetSuccessCount()).isEqualTo(target);
        ArgumentCaptor<LocalDateTime> dueAtCaptor = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(cardMapper).updateSchedule(
                eq(1L), eq("ACTIVE"), eq(new BigDecimal("2.5000")), eq(0), eq(1), eq(1),
                dueAtCaptor.capture(), any(), eq(null), any());
        assertThat(dueAtCaptor.getValue()).isEqualTo(LocalDateTime.of(2027, 1, 1, 7, 0));
        verify(attemptMapper).insertAttempt(any());
    }

    @Test
    void explicitGenerationRetryShouldPersistDerivedQuestion() {
        stubLocalUser();
        ReviewCard card = card("ACTIVE", LocalDateTime.now().plusDays(1));
        ReviewCycle cycle = cycle(1, 4);
        ReviewCycleQuestion original = cycleQuestion("PASSED", "ORIGINAL", 1);
        when(cardMapper.selectForUpdateByIdAndUserId(1L, 1L)).thenReturn(card);
        when(cycleMapper.selectCurrentForUpdateByCardId(1L)).thenReturn(cycle);
        when(userErrorTypeMapper.selectActiveByIdAndUserId(2L, 1L)).thenReturn(userErrorType());
        when(errorTypeMapper.selectEnabledLeafById(3L)).thenReturn(errorType());
        when(cycleQuestionMapper.selectProgress(eq(20L), any()))
                .thenReturn(progress(1, 1, 0, 0, 0, 0, 0));
        when(cycleQuestionMapper.selectAllByCycleId(20L)).thenReturn(List.of(original));
        when(questionMapper.selectQuestionsByIds(List.of(100L))).thenReturn(List.of(question()));
        when(answerMapper.selectActiveAnswersByQuestionIds(List.of(100L))).thenReturn(List.of(answer()));
        Tag selectedTag = new Tag();
        selectedTag.setId(5L);
        selectedTag.setTagType("SCENE");
        selectedTag.setParentId(4L);
        selectedTag.setCode("DAILY_TRAVEL");
        selectedTag.setName("日常出行");
        selectedTag.setDescription("日常交通出行场景");
        Tag parentTag = new Tag();
        parentTag.setId(4L);
        parentTag.setTagType("SCENE");
        parentTag.setCode("DAILY_LIFE");
        parentTag.setName("日常生活");
        when(dictionaryCacheService.getEnabledTagsByType("SCENE")).thenReturn(List.of(parentTag, selectedTag));
        when(dictionaryCacheService.getEnabledTagsByType("FUNCTION")).thenReturn(List.of());
        when(questionClient.generateQuestion(any(), any(), any())).thenReturn("""
                {"question":{"sourceText":"我准时赶上了公交车。","contextText":"日常出行","grammarPoint":"に間に合う","tagCodes":["DAILY_TRAVEL"],"answers":[{"answerText":"バスに間に合いました。","answerType":"STANDARD","primaryAnswer":true,"sortOrder":0}]}}
                """);
        when(questionMapper.insertQuestion(any())).thenAnswer(invocation -> {
            Question derived = invocation.getArgument(0);
            derived.setId(101L);
            return 1;
        });
        when(cycleQuestionMapper.insertQuestion(any())).thenAnswer(invocation -> {
            ReviewCycleQuestion derived = invocation.getArgument(0);
            derived.setId(31L);
            return 1;
        });

        var result = service.generateDerivedQuestion(1L);

        assertThat(result.questionId()).isEqualTo(101L);
        assertThat(result.cycleQuestionId()).isEqualTo(31L);
        ArgumentCaptor<Question> questionCaptor = ArgumentCaptor.forClass(Question.class);
        verify(questionMapper).insertQuestion(questionCaptor.capture());
        assertThat(questionCaptor.getValue().getSourceType()).isEqualTo("REVIEW_DERIVED");
        verify(questionClient).generateQuestion(any(),
                argThat(options -> options.size() == 1 && "DAILY_TRAVEL".equals(options.getFirst().code())),
                anyList());
        verify(answerMapper).insertQuestionAnswer(any());
        verify(questionTagMapper).insertQuestionTag(101L, 5L);
    }

    @Test
    void createExpressionCardShouldStartUnreviewedWithoutFailure() {
        when(cardMapper.insertCardIfAbsent(any())).thenAnswer(invocation -> {
            invocation.<ReviewCard>getArgument(0).setId(1L);
            return 1;
        });
        when(cycleMapper.insertCycle(any())).thenAnswer(invocation -> {
            invocation.<ReviewCycle>getArgument(0).setId(20L);
            return 1;
        });

        ReviewCard card = service.createExpressionCard(1L, 100L, 2L, LocalDateTime.of(2026, 12, 31, 23, 59));

        assertThat(card.getDueAt()).isEqualTo(LocalDateTime.of(2027, 1, 1, 7, 0));
        assertThat(card.getLapseCount()).isZero();
        assertThat(card.getFsrsStability()).isNull();
        ArgumentCaptor<ReviewCycle> cycleCaptor = ArgumentCaptor.forClass(ReviewCycle.class);
        verify(cycleMapper).insertCycle(cycleCaptor.capture());
        assertThat(cycleCaptor.getValue().getTargetSuccessCount()).isEqualTo(6);
        assertThat(cycleCaptor.getValue().getFailedReviewCount()).isZero();
        ArgumentCaptor<ReviewCycleQuestion> questionCaptor = ArgumentCaptor.forClass(ReviewCycleQuestion.class);
        verify(cycleQuestionMapper).insertQuestion(questionCaptor.capture());
        assertThat(questionCaptor.getValue().getReviewStatus()).isEqualTo("PENDING");
        assertThat(questionCaptor.getValue().getAttemptCount()).isZero();
        verify(attemptMapper, never()).insertAttempt(any());
    }

    @Test
    void expressionCardShouldBeReviewedWithoutErrorType() {
        stubReadyAttempt("PENDING", "ORIGINAL", 0, 6);
        UserErrorType focus = userErrorType();
        focus.setFocusType(ReviewFocusType.EXPRESSION);
        focus.setErrorTypeId(null);
        focus.setOriginalExpression("電車に乗れました");
        when(userErrorTypeMapper.selectActiveByIdAndUserId(2L, 1L)).thenReturn(focus);
        when(cycleQuestionMapper.selectAllByCycleId(20L)).thenReturn(List.of(cycleQuestion("PENDING", "ORIGINAL", 0)));
        when(scoringClient.scoreAnswer(any())).thenReturn("""
                {"review":{"quality":2,"targetErrorResolved":false,"feedback":"这句没问题，但这张卡片要练的是另一种说法。","scores":{"grammarVocabularyScore":95,"naturalFluencyScore":95,"scenarioAdaptationScore":95,"informationCompletenessScore":95},"errorAnalysis":[]}}
                """);
        when(cycleQuestionMapper.selectProgress(eq(20L), any())).thenReturn(progress(1, 0, 1, 0, 1, 0, 0));

        var result = service.submitReviewAttempt(1L, new ReviewAttemptRequest(30L, "電車に乗れました"));

        assertThat(result.result()).isEqualTo("FAIL");
        verify(errorTypeMapper, never()).selectEnabledLeafById(any());
    }

    @Test
    void derivedExpressionQuestionShouldBeScoredAgainstOriginalTarget() {
        stubReadyAttempt("PENDING", "DERIVED", 1, 6);
        UserErrorType focus = userErrorType();
        focus.setFocusType(ReviewFocusType.EXPRESSION);
        when(userErrorTypeMapper.selectActiveByIdAndUserId(2L, 1L)).thenReturn(focus);
        ReviewCycleQuestion original = cycleQuestion("PASSED", "ORIGINAL", 1);
        original.setQuestionId(77L);
        when(cycleQuestionMapper.selectAllByCycleId(20L))
                .thenReturn(List.of(original, cycleQuestion("PENDING", "DERIVED", 0)));
        when(cycleQuestionMapper.selectActiveDerived(20L)).thenReturn(cycleQuestion("PENDING", "DERIVED", 0));
        QuestionAnswer reference = new QuestionAnswer();
        reference.setAnswerText("参考の言い方です");
        reference.setPrimaryAnswer(false);
        QuestionAnswer target = new QuestionAnswer();
        target.setAnswerText("原題の目標表現です");
        target.setPrimaryAnswer(true);
        when(answerMapper.selectActiveAnswersByQuestionId(77L)).thenReturn(List.of(reference, target));
        when(scoringClient.scoreAnswer(any())).thenReturn("""
                {"review":{"quality":5,"targetErrorResolved":true,"feedback":"用出了目标说法。","scores":{"grammarVocabularyScore":95,"naturalFluencyScore":95,"scenarioAdaptationScore":95,"informationCompletenessScore":95},"errorAnalysis":[]}}
                """);
        when(cycleQuestionMapper.selectProgress(eq(20L), any())).thenReturn(progress(1, 1, 0, 0, 1, 0, 0));

        service.submitReviewAttempt(1L, new ReviewAttemptRequest(30L, "電車に間に合いました"));

        ArgumentCaptor<AiQuestionPrompt> prompt = ArgumentCaptor.forClass(AiQuestionPrompt.class);
        verify(scoringClient).scoreAnswer(prompt.capture());
        assertThat(prompt.getValue().userPrompt()).contains("\"targetExpression\" : \"原題の目標表現です\"");
    }

    @Test
    void practiceErrorShouldNotBeAppendedToExpressionCard() {
        UserErrorType focus = userErrorType();
        focus.setFocusType(ReviewFocusType.EXPRESSION);
        when(userErrorTypeMapper.selectActiveByIdAndUserId(2L, 1L)).thenReturn(focus);

        assertThatThrownBy(() -> service.recordPracticeError(1L, 50L, 100L, 2L, LocalDateTime.now()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("表达卡片");

        verify(cardMapper, never()).insertCardIfAbsent(any());
    }

    private ReviewCard stubReadyAttempt(String status, String role, int successfulCount, int targetCount) {
        stubLocalUser();
        ReviewCard card = card("ACTIVE", LocalDateTime.now().minusMinutes(1));
        ReviewCycle cycle = cycle(successfulCount, targetCount);
        ReviewCycleQuestion cycleQuestion = cycleQuestion(status, role, 0);
        when(cardMapper.selectByIdAndUserId(1L, 1L)).thenReturn(card);
        when(cardMapper.selectForUpdateByIdAndUserId(1L, 1L)).thenReturn(card);
        when(cycleMapper.selectCurrentByCardId(1L)).thenReturn(cycle);
        when(cycleMapper.selectCurrentForUpdateByCardId(1L))
                .thenAnswer(invocation -> cycleMapper.selectCurrentByCardId(1L));
        when(cycleQuestionMapper.selectByIdAndCycleId(30L, 20L)).thenReturn(cycleQuestion);
        when(cycleQuestionMapper.selectLatestRetry(20L))
                .thenReturn("RETRY".equals(status) ? cycleQuestion : null);
        when(questionMapper.selectActiveQuestionById(100L)).thenReturn(question());
        when(answerMapper.selectActiveAnswersByQuestionId(100L)).thenReturn(List.of(answer()));
        when(userErrorTypeMapper.selectActiveByIdAndUserId(2L, 1L)).thenReturn(userErrorType());
        when(errorTypeMapper.selectEnabledLeafById(3L)).thenReturn(errorType());
        when(dictionaryCacheService.getEnabledLeafErrorTypes()).thenReturn(List.of(errorTypeOption()));
        when(userAnswerMapper.insertUserAnswer(any())).thenAnswer(invocation -> {
            UserAnswer userAnswer = invocation.getArgument(0);
            userAnswer.setId(40L);
            return 1;
        });
        return card;
    }

    private void stubLocalUser() {
        User user = new User();
        user.setId(1L);
        user.setUserCode("LOCAL_DEFAULT");
        when(userMapper.selectEnabledUserByCode("LOCAL_DEFAULT")).thenReturn(user);
    }

    private ReviewCard card(String status, LocalDateTime dueAt) {
        ReviewCard card = new ReviewCard();
        card.setId(1L);
        card.setUserId(1L);
        card.setUserErrorTypeId(2L);
        card.setStatus(status);
        card.setEaseFactor(new BigDecimal("2.5000"));
        card.setRepetitionCount(0);
        card.setIntervalDays(1);
        card.setLapseCount(0);
        card.setDueAt(dueAt);
        return card;
    }

    private ReviewCycle cycle(int successfulCount, int targetCount) {
        return cycle(successfulCount, targetCount, 0);
    }

    private ReviewCycle cycle(int successfulCount, int targetCount, int failedCount) {
        ReviewCycle cycle = new ReviewCycle();
        cycle.setId(20L);
        cycle.setReviewCardId(1L);
        cycle.setCycleNo(1);
        cycle.setStatus("IN_PROGRESS");
        cycle.setSuccessfulReviewCount(successfulCount);
        cycle.setFailedReviewCount(failedCount);
        cycle.setTargetSuccessCount(targetCount);
        cycle.setVerificationRequiredAfter(LocalDateTime.now().minusDays(1));
        return cycle;
    }

    private ReviewCycleQuestion cycleQuestion(String status, String role, int attemptCount) {
        ReviewCycleQuestion question = new ReviewCycleQuestion();
        question.setId(30L);
        question.setReviewCycleId(20L);
        question.setQuestionId(100L);
        question.setQuestionRole(role);
        question.setReviewStatus(status);
        question.setAttemptCount(attemptCount);
        question.setSortOrder(0);
        question.setLastAttemptAt(LocalDateTime.now().minusDays(1));
        return question;
    }

    private ReviewCycleProgressRow progress(
            int originals,
            int originalsPassed,
            int retries,
            int pending,
            int active,
            int derived,
            int verifiedDerived
    ) {
        ReviewCycleProgressRow row = new ReviewCycleProgressRow();
        row.setOriginalQuestionCount(originals);
        row.setOriginalPassedCount(originalsPassed);
        row.setRetryQuestionCount(retries);
        row.setPendingQuestionCount(pending);
        row.setActiveQuestionCount(active);
        row.setDerivedQuestionCount(derived);
        row.setVerifiedDerivedPassedCount(verifiedDerived);
        return row;
    }

    private ReviewAttemptHistoryRow reviewHistoryRow(
            Long id,
            int cycleNo,
            String questionRole,
            String sourceText,
            String referenceAnswer,
            String answerText,
            String result,
            String totalScore,
            int quality,
            LocalDateTime createdAt
    ) {
        ReviewAttemptHistoryRow row = new ReviewAttemptHistoryRow();
        row.setId(id);
        row.setCycleNo(cycleNo);
        row.setQuestionRole(questionRole);
        row.setSourceText(sourceText);
        row.setReferenceAnswer(referenceAnswer);
        row.setAnswerText(answerText);
        row.setResult(result);
        row.setTotalScore(new BigDecimal(totalScore));
        row.setQuality(quality);
        row.setCreatedAt(createdAt);
        return row;
    }

    private Question question() {
        Question question = new Question();
        question.setId(100L);
        question.setQuestionType("TRANSLATION_ZH_TO_JA");
        question.setSourceText("我赶上了电车。");
        question.setContextText("日常交流");
        question.setLevel("N4");
        question.setDifficulty(2);
        question.setGrammarPoint("に間に合う");
        question.setSpoken(true);
        question.setBusiness(false);
        question.setExam(false);
        question.setSourceType("MANUAL");
        question.setEnabled(true);
        question.setDeleted(false);
        return question;
    }

    private QuestionAnswer answer() {
        QuestionAnswer answer = new QuestionAnswer();
        answer.setId(10L);
        answer.setQuestionId(100L);
        answer.setAnswerText("電車に間に合いました。");
        answer.setAnswerType("STANDARD");
        answer.setPrimaryAnswer(true);
        answer.setSortOrder(0);
        return answer;
    }

    private UserErrorType userErrorType() {
        UserErrorType type = new UserErrorType();
        type.setId(2L);
        type.setUserId(1L);
        type.setErrorTypeId(3L);
        type.setName("赶上交通工具时误用を");
        type.setDescription("表示赶上交通工具时应使用に。");
        type.setStatus("ACTIVE");
        return type;
    }

    private ErrorType errorType() {
        ErrorType type = new ErrorType();
        type.setId(3L);
        type.setCode("PARTICLE_CASE");
        type.setName("格助词");
        return type;
    }

    private AiErrorTypeOptionDTO errorTypeOption() {
        return new AiErrorTypeOptionDTO(3L, "PARTICLE_CASE", "格助词", "说明", "PARTICLE", "助词");
    }
}
