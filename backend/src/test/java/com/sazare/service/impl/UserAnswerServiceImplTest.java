package com.sazare.service.impl;

import com.sazare.common.ReviewFocusType;
import com.sazare.dto.UserAnswerDetailRow;
import com.sazare.dto.UserAnswerErrorConfirmItemRequest;
import com.sazare.dto.UserAnswerErrorConfirmRequest;
import com.sazare.dto.ReviewCardCreateRequest;
import com.sazare.dto.UserAnswerListItemRow;
import com.sazare.dto.UserAnswerQueryRequest;
import com.sazare.entity.QuestionAnswer;
import com.sazare.entity.Question;
import com.sazare.entity.ReviewCard;
import com.sazare.entity.ErrorType;
import com.sazare.entity.Tag;
import com.sazare.entity.User;
import com.sazare.entity.UserAnswer;
import com.sazare.entity.UserAnswerError;
import com.sazare.entity.UserErrorType;
import com.sazare.event.ReviewQuestionTagEnrichmentRequestedEvent;
import com.sazare.exception.BusinessException;
import com.sazare.exception.ErrorCode;
import com.sazare.mapper.QuestionAnswerMapper;
import com.sazare.mapper.QuestionMapper;
import com.sazare.mapper.QuestionTagMapper;
import com.sazare.mapper.ErrorTypeMapper;
import com.sazare.mapper.TagMapper;
import com.sazare.mapper.UserAnswerErrorMapper;
import com.sazare.mapper.UserAnswerMapper;
import com.sazare.mapper.UserErrorTypeMapper;
import com.sazare.mapper.UserMapper;
import com.sazare.service.ReviewService;
import com.sazare.service.answer.CustomReviewCardService;
import com.sazare.service.answer.PracticeReviewQuestionWriter;
import com.sazare.service.answer.UserAnswerErrorConfirmationService;
import com.sazare.service.UserAnswerService;
import com.sazare.vo.PageVO;
import com.sazare.vo.UserAnswerDetailVO;
import com.sazare.vo.UserAnswerErrorVO;
import com.sazare.vo.UserAnswerListItemVO;
import com.sazare.vo.ReviewCardCreatedVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserAnswerServiceImplTest {

    private UserMapper userMapper;
    private UserAnswerMapper userAnswerMapper;
    private TagMapper tagMapper;
    private QuestionAnswerMapper questionAnswerMapper;
    private QuestionMapper questionMapper;
    private QuestionTagMapper questionTagMapper;
    private ErrorTypeMapper errorTypeMapper;
    private UserErrorTypeMapper userErrorTypeMapper;
    private UserAnswerErrorMapper userAnswerErrorMapper;
    private ReviewService reviewService;
    private ApplicationEventPublisher eventPublisher;
    private UserAnswerServiceImpl userAnswerService;

    @BeforeEach
    void setUp() {
        userMapper = mock(UserMapper.class);
        userAnswerMapper = mock(UserAnswerMapper.class);
        tagMapper = mock(TagMapper.class);
        questionAnswerMapper = mock(QuestionAnswerMapper.class);
        questionMapper = mock(QuestionMapper.class);
        questionTagMapper = mock(QuestionTagMapper.class);
        errorTypeMapper = mock(ErrorTypeMapper.class);
        userErrorTypeMapper = mock(UserErrorTypeMapper.class);
        userAnswerErrorMapper = mock(UserAnswerErrorMapper.class);
        reviewService = mock(ReviewService.class);
        eventPublisher = mock(ApplicationEventPublisher.class);
        when(questionMapper.selectQuestionById(any())).thenReturn(shortQuestion());
        PracticeReviewQuestionWriter reviewQuestionWriter = new PracticeReviewQuestionWriter(
                questionMapper, questionAnswerMapper, tagMapper, questionTagMapper, eventPublisher);
        userAnswerService = new UserAnswerServiceImpl(
                userMapper,
                userAnswerMapper,
                tagMapper,
                questionAnswerMapper,
                userErrorTypeMapper,
                new UserAnswerErrorConfirmationService(
                        questionMapper,
                        questionAnswerMapper,
                        userErrorTypeMapper,
                        userAnswerErrorMapper,
                        reviewQuestionWriter,
                        reviewService
                ),
                new CustomReviewCardService(
                        questionMapper,
                        userErrorTypeMapper,
                        reviewQuestionWriter,
                        reviewService
                )
        );
    }

    @Test
    void listUserAnswersShouldReturnPagedRecords() {
        User user = localUser();
        UserAnswerListItemRow row = userAnswerRow();
        when(userMapper.selectEnabledUserByCode("LOCAL_DEFAULT")).thenReturn(user);
        when(userAnswerMapper.countUserAnswers(eq(1L), any())).thenReturn(1L);
        when(userAnswerMapper.selectUserAnswerList(eq(1L), any(), eq(20), eq(0L))).thenReturn(List.of(row));

        PageVO<UserAnswerListItemVO> page = userAnswerService.listUserAnswers(new UserAnswerQueryRequest(
                null,
                null,
                null,
                null,
                null,
                null,
                null
        ));

        assertThat(page.total()).isEqualTo(1);
        assertThat(page.page()).isEqualTo(1);
        assertThat(page.size()).isEqualTo(20);
        assertThat(page.items()).hasSize(1);
        UserAnswerListItemVO item = page.items().getFirst();
        assertThat(item.id()).isEqualTo(10L);
        assertThat(item.questionId()).isEqualTo(100L);
        assertThat(item.questionType()).isEqualTo("TRANSLATION_ZH_TO_JA");
        assertThat(item.sourceText()).isEqualTo("我明天下午要去银行办理转账。");
        assertThat(item.level()).isEqualTo("N4");
        assertThat(item.difficulty()).isEqualTo(3);
        assertThat(item.answerStatus()).isEqualTo("REVIEWED");
        assertThat(item.scores().grammarVocabularyScore()).isEqualTo(90);
        assertThat(item.totalScore()).isEqualByComparingTo("88.75");
    }

    @Test
    void listUserAnswersShouldPassFiltersAndPaginationToMapper() {
        User user = localUser();
        when(userMapper.selectEnabledUserByCode("LOCAL_DEFAULT")).thenReturn(user);
        when(userAnswerMapper.countUserAnswers(eq(1L), any())).thenReturn(2L);
        when(userAnswerMapper.selectUserAnswerList(eq(1L), any(), eq(10), eq(20L))).thenReturn(List.of());

        userAnswerService.listUserAnswers(new UserAnswerQueryRequest(
                " REVIEWED ",
                100L,
                " N4 ",
                new BigDecimal("60"),
                new BigDecimal("90"),
                3,
                10
        ));

        ArgumentCaptor<UserAnswerQueryRequest> requestCaptor = ArgumentCaptor.forClass(UserAnswerQueryRequest.class);
        verify(userAnswerMapper).countUserAnswers(eq(1L), requestCaptor.capture());
        UserAnswerQueryRequest request = requestCaptor.getValue();
        assertThat(request.answerStatus()).isEqualTo("REVIEWED");
        assertThat(request.questionId()).isEqualTo(100L);
        assertThat(request.level()).isEqualTo("N4");
        assertThat(request.minTotalScore()).isEqualByComparingTo("60");
        assertThat(request.maxTotalScore()).isEqualByComparingTo("90");
        verify(userAnswerMapper).selectUserAnswerList(eq(1L), any(), eq(10), eq(20L));
    }

    @Test
    void listUserAnswersShouldReturnEmptyPageWhenTotalIsZero() {
        User user = localUser();
        when(userMapper.selectEnabledUserByCode("LOCAL_DEFAULT")).thenReturn(user);
        when(userAnswerMapper.countUserAnswers(eq(1L), any())).thenReturn(0L);

        PageVO<UserAnswerListItemVO> page = userAnswerService.listUserAnswers(new UserAnswerQueryRequest(
                "FAILED",
                null,
                null,
                null,
                null,
                2,
                20
        ));

        assertThat(page.items()).isEmpty();
        assertThat(page.total()).isZero();
        assertThat(page.page()).isEqualTo(2);
        assertThat(page.size()).isEqualTo(20);
        verify(userAnswerMapper, never()).selectUserAnswerList(any(), any(), any(Integer.class), any(Long.class));
    }

    @Test
    void listUserAnswersShouldRejectInvalidScoreRange() {
        assertThatThrownBy(() -> userAnswerService.listUserAnswers(new UserAnswerQueryRequest(
                null,
                null,
                null,
                new BigDecimal("90"),
                new BigDecimal("60"),
                1,
                20
        )))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("minTotalScore 不能大于 maxTotalScore");

        verify(userMapper, never()).selectEnabledUserByCode(any());
    }

    @Test
    void listUserAnswersShouldRejectMissingLocalUser() {
        when(userMapper.selectEnabledUserByCode("LOCAL_DEFAULT")).thenReturn(null);

        assertThatThrownBy(() -> userAnswerService.listUserAnswers(new UserAnswerQueryRequest(
                null,
                null,
                null,
                null,
                null,
                1,
                20
        )))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("本地用户不存在或不可用");

        verify(userAnswerMapper, never()).countUserAnswers(any(), any());
    }

    @Test
    void getUserAnswerDetailShouldReturnQuestionAnswerTagsAndReviewSummary() {
        User user = localUser();
        UserAnswerDetailRow row = userAnswerDetailRow();
        Tag tag = sceneTag();
        QuestionAnswer standardAnswer = questionAnswer(1L, "STANDARD", true, "明日の午後、銀行へ振り込みに行きます。", 0);
        QuestionAnswer referenceAnswer = questionAnswer(2L, "REFERENCE", false, "明日の午後、銀行で振込をします。", 1);
        when(userMapper.selectEnabledUserByCode("LOCAL_DEFAULT")).thenReturn(user);
        when(userAnswerMapper.selectUserAnswerDetail(1L, 10L)).thenReturn(row);
        when(tagMapper.selectEnabledTagsByQuestionId(100L)).thenReturn(List.of(tag));
        when(questionAnswerMapper.selectActiveAnswersByQuestionId(100L)).thenReturn(List.of(standardAnswer, referenceAnswer));

        UserAnswerDetailVO detail = userAnswerService.getUserAnswerDetail(10L);

        assertThat(detail.id()).isEqualTo(10L);
        assertThat(detail.questionId()).isEqualTo(100L);
        assertThat(detail.sourceText()).isEqualTo("我明天下午要去银行办理转账。");
        assertThat(detail.contextText()).isEqualTo("银行柜台场景。");
        assertThat(detail.grammarPoint()).isEqualTo("に行きます");
        assertThat(detail.tags()).hasSize(1);
        assertThat(detail.tags().getFirst().code()).isEqualTo("BANK");
        assertThat(detail.answers()).hasSize(2);
        assertThat(detail.answers().getFirst().answerType()).isEqualTo("STANDARD");
        assertThat(detail.answerText()).isEqualTo("明日の午後、銀行へ振り込みに行きます。");
        assertThat(detail.scores().naturalFluencyScore()).isEqualTo(85);
        assertThat(detail.totalScore()).isEqualByComparingTo("88.75");
        assertThat(detail.overallComment()).isEqualTo("整体表达自然，信息完整。");
    }

    @Test
    void getUserAnswerDetailShouldRejectMissingRecord() {
        User user = localUser();
        when(userMapper.selectEnabledUserByCode("LOCAL_DEFAULT")).thenReturn(user);
        when(userAnswerMapper.selectUserAnswerDetail(1L, 999L)).thenReturn(null);

        assertThatThrownBy(() -> userAnswerService.getUserAnswerDetail(999L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("答题记录不存在或已删除");

        verify(tagMapper, never()).selectEnabledTagsByQuestionId(any());
        verify(questionAnswerMapper, never()).selectActiveAnswersByQuestionId(any());
    }

    @Test
    void getUserAnswerDetailShouldRejectMissingLocalUser() {
        when(userMapper.selectEnabledUserByCode("LOCAL_DEFAULT")).thenReturn(null);

        assertThatThrownBy(() -> userAnswerService.getUserAnswerDetail(10L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("本地用户不存在或不可用");

        verify(userAnswerMapper, never()).selectUserAnswerDetail(any(), any());
    }

    @Test
    void confirmUserAnswerErrorsShouldCreateUserErrorTypeAndErrorRecord() {
        User user = localUser();
        UserAnswer answer = reviewedUserAnswer();
        when(userMapper.selectEnabledUserByCode("LOCAL_DEFAULT")).thenReturn(user);
        when(userAnswerMapper.selectActiveUserAnswerById(1L, 10L)).thenReturn(answer);
        when(userErrorTypeMapper.insertUserErrorType(any())).thenAnswer(invocation -> {
            UserErrorType userErrorType = invocation.getArgument(0);
            userErrorType.setId(20L);
            return 1;
        });
        when(userAnswerErrorMapper.insertUserAnswerError(any())).thenAnswer(invocation -> {
            com.sazare.entity.UserAnswerError error = invocation.getArgument(0);
            error.setId(30L);
            return 1;
        });

        List<UserAnswerErrorVO> errors = userAnswerService.confirmUserAnswerErrors(
                10L,
                new UserAnswerErrorConfirmRequest(List.of(new UserAnswerErrorConfirmItemRequest(
                        "NEW_USER_ERROR_TYPE",
                        9L,
                        null,
                        "移动场所的助词",
                        "表示移动场所时，散步使用を而不是で。",
                        "公園で散歩します",
                        "表示移动场所时助词使用错误。",
                        "公園を散歩します。",
                        "MEDIUM",
                        0
                )))
        );

        assertThat(errors).singleElement()
                .extracting(UserAnswerErrorVO::id, UserAnswerErrorVO::errorTypeId, UserAnswerErrorVO::userErrorTypeId)
                .containsExactly(30L, 9L, 20L);
        ArgumentCaptor<com.sazare.entity.UserAnswerError> errorCaptor = ArgumentCaptor.forClass(
                com.sazare.entity.UserAnswerError.class
        );
        verify(userAnswerErrorMapper).insertUserAnswerError(errorCaptor.capture());
        assertThat(errorCaptor.getValue().getUserId()).isEqualTo(1L);
        assertThat(errorCaptor.getValue().getQuestionId()).isEqualTo(100L);
        verify(reviewService).recordPracticeError(eq(1L), eq(10L), eq(100L), eq(20L), any());
    }

    @Test
    void confirmUserAnswerErrorsShouldUseExistingUserErrorType() {
        User user = localUser();
        UserAnswer answer = reviewedUserAnswer();
        UserErrorType userErrorType = new UserErrorType();
        userErrorType.setId(20L);
        userErrorType.setUserId(1L);
        userErrorType.setErrorTypeId(9L);
        userErrorType.setStatus("ACTIVE");
        when(userMapper.selectEnabledUserByCode("LOCAL_DEFAULT")).thenReturn(user);
        when(userAnswerMapper.selectActiveUserAnswerById(1L, 10L)).thenReturn(answer);
        when(userErrorTypeMapper.selectActiveByIdAndUserId(20L, 1L)).thenReturn(userErrorType);
        when(userAnswerErrorMapper.insertUserAnswerError(any())).thenReturn(1);

        userAnswerService.confirmUserAnswerErrors(
                10L,
                new UserAnswerErrorConfirmRequest(List.of(new UserAnswerErrorConfirmItemRequest(
                        "EXISTING_USER_ERROR_TYPE",
                        null,
                        20L,
                        null,
                        null,
                        "公園で散歩します",
                        "表示移动场所时助词使用错误。",
                        "公園を散歩します。",
                        "MEDIUM",
                        0
                )))
        );

        verify(userErrorTypeMapper).selectActiveByIdAndUserId(20L, 1L);
        verify(userErrorTypeMapper, never()).insertUserErrorType(any());
        verify(reviewService).recordPracticeError(eq(1L), eq(10L), eq(100L), eq(20L), any());
    }

    @Test
    void confirmUserAnswerErrorsShouldRejectUnreviewedAnswer() {
        User user = localUser();
        UserAnswer answer = reviewedUserAnswer();
        answer.setAnswerStatus("SUBMITTED");
        when(userMapper.selectEnabledUserByCode("LOCAL_DEFAULT")).thenReturn(user);
        when(userAnswerMapper.selectActiveUserAnswerById(1L, 10L)).thenReturn(answer);

        assertThatThrownBy(() -> userAnswerService.confirmUserAnswerErrors(
                10L,
                new UserAnswerErrorConfirmRequest(List.of(new UserAnswerErrorConfirmItemRequest(
                        "EXISTING_USER_ERROR_TYPE",
                        null,
                        20L,
                        null,
                        null,
                        "公園で散歩します",
                        "表示移动场所时助词使用错误。",
                        "公園を散歩します。",
                        "MEDIUM",
                        0
                )))
        )).isInstanceOf(BusinessException.class)
                .hasMessageContaining("仅已评分的作答");

        verify(userAnswerErrorMapper, never()).insertUserAnswerError(any());
    }

    @Test
    void confirmArticleOmissionShouldCreateShortSentenceQuestionAndReuseReviewFlow() {
        User user = localUser();
        UserAnswer answer = reviewedUserAnswer();
        Question article = articleQuestion();
        UserErrorType userErrorType = new UserErrorType();
        userErrorType.setId(20L);
        userErrorType.setUserId(1L);
        userErrorType.setErrorTypeId(9L);
        userErrorType.setName("文章关键信息漏译");
        userErrorType.setStatus("ACTIVE");
        when(userMapper.selectEnabledUserByCode("LOCAL_DEFAULT")).thenReturn(user);
        when(userAnswerMapper.selectActiveUserAnswerById(1L, 10L)).thenReturn(answer);
        when(questionMapper.selectQuestionById(100L)).thenReturn(article);
        when(userErrorTypeMapper.selectActiveByIdAndUserId(20L, 1L)).thenReturn(userErrorType);
        when(questionAnswerMapper.selectActiveAnswersByQuestionId(100L)).thenReturn(List.of(questionAnswer(
                200L,
                "STANDARD",
                true,
                "先週、友人と京都へ旅行しました。\n\n天気はよくありませんでしたが、楽しく過ごしました。",
                0
        )));
        when(questionMapper.insertQuestion(any())).thenAnswer(invocation -> {
            Question question = invocation.getArgument(0);
            question.setId(500L);
            return 1;
        });
        List<UserAnswerErrorVO> result = userAnswerService.confirmUserAnswerErrors(
                10L,
                new UserAnswerErrorConfirmRequest(List.of(new UserAnswerErrorConfirmItemRequest(
                        "EXISTING_USER_ERROR_TYPE",
                        null,
                        20L,
                        null,
                        null,
                        "天气不太好，但我们过得很愉快。",
                        "漏译了天气和感受信息。",
                        "天気はよくありませんでしたが、楽しく過ごしました。",
                        "HIGH",
                        0
                )))
        );

        assertThat(result).hasSize(1);
        ArgumentCaptor<Question> questionCaptor = ArgumentCaptor.forClass(Question.class);
        verify(questionMapper).insertQuestion(questionCaptor.capture());
        assertThat(questionCaptor.getValue().getQuestionType()).isEqualTo("TRANSLATION_ZH_TO_JA");
        assertThat(questionCaptor.getValue().getSourceType()).isEqualTo("REVIEW_DERIVED");
        assertThat(questionCaptor.getValue().getSourceText()).isEqualTo("天气不太好，但我们过得很愉快。");
        ArgumentCaptor<QuestionAnswer> answerCaptor = ArgumentCaptor.forClass(QuestionAnswer.class);
        verify(questionAnswerMapper).insertQuestionAnswer(answerCaptor.capture());
        assertThat(answerCaptor.getValue().getAnswerText())
                .isEqualTo("天気はよくありませんでしたが、楽しく過ごしました。");
        verify(eventPublisher).publishEvent(new ReviewQuestionTagEnrichmentRequestedEvent(500L));
        verify(questionTagMapper, never()).insertQuestionTag(eq(500L), any());
        verify(reviewService).recordPracticeErrors(eq(1L), eq(10L), eq(List.of(500L)), eq(20L), any());
    }

    @Test
    void confirmCorrectionErrorShouldCreateTranslationReviewQuestionWithoutOriginalQuestion() {
        User user = localUser();
        UserAnswer correction = reviewedUserAnswer();
        correction.setQuestionId(null);
        correction.setAnswerText("私は昨日、図書館を行きました。");
        correction.setAiRevisedText("私は昨日、図書館へ行きました。");
        UserErrorType userErrorType = new UserErrorType();
        userErrorType.setId(20L);
        userErrorType.setUserId(1L);
        userErrorType.setErrorTypeId(9L);
        userErrorType.setName("移动目的地误用助词を");
        userErrorType.setStatus("ACTIVE");
        when(userMapper.selectEnabledUserByCode("LOCAL_DEFAULT")).thenReturn(user);
        when(userAnswerMapper.selectActiveUserAnswerById(1L, 10L)).thenReturn(correction);
        when(userErrorTypeMapper.selectActiveByIdAndUserId(20L, 1L)).thenReturn(userErrorType);
        when(questionMapper.insertQuestion(any())).thenAnswer(invocation -> {
            Question question = invocation.getArgument(0);
            question.setId(500L);
            return 1;
        });

        List<UserAnswerErrorVO> result = userAnswerService.confirmUserAnswerErrors(
                10L,
                new UserAnswerErrorConfirmRequest(List.of(new UserAnswerErrorConfirmItemRequest(
                        "EXISTING_USER_ERROR_TYPE",
                        null,
                        20L,
                        null,
                        null,
                        "図書館を行きました",
                        "移动目的地的助词错误。",
                        "私は昨日、図書館へ行きました。",
                        "我昨天去了图书馆。",
                        "MEDIUM",
                        0
                )))
        );

        assertThat(result).hasSize(1);
        ArgumentCaptor<com.sazare.entity.UserAnswerError> errorCaptor = ArgumentCaptor.forClass(
                com.sazare.entity.UserAnswerError.class);
        verify(userAnswerErrorMapper).insertUserAnswerError(errorCaptor.capture());
        assertThat(errorCaptor.getValue().getQuestionId()).isNull();

        ArgumentCaptor<Question> questionCaptor = ArgumentCaptor.forClass(Question.class);
        verify(questionMapper).insertQuestion(questionCaptor.capture());
        assertThat(questionCaptor.getValue().getSourceText()).isEqualTo("我昨天去了图书馆。");
        assertThat(questionCaptor.getValue().getLevel()).isEqualTo("N3");
        assertThat(questionCaptor.getValue().getDifficulty()).isEqualTo(3);
        assertThat(questionCaptor.getValue().getSourceType()).isEqualTo("REVIEW_DERIVED");

        ArgumentCaptor<QuestionAnswer> answerCaptor = ArgumentCaptor.forClass(QuestionAnswer.class);
        verify(questionAnswerMapper).insertQuestionAnswer(answerCaptor.capture());
        assertThat(answerCaptor.getValue().getAnswerText()).isEqualTo("私は昨日、図書館へ行きました。");
        verify(eventPublisher).publishEvent(new ReviewQuestionTagEnrichmentRequestedEvent(500L));
        verify(reviewService).recordPracticeErrors(eq(1L), eq(10L), eq(List.of(500L)), eq(20L), any());
    }

    @Test
    void createReviewCardShouldCreateDerivedQuestionForShortAnswer() {
        User user = localUser();
        UserAnswer answer = reviewedUserAnswer();
        when(userMapper.selectEnabledUserByCode("LOCAL_DEFAULT")).thenReturn(user);
        when(userAnswerMapper.selectActiveUserAnswerById(1L, 10L)).thenReturn(answer);
        when(userErrorTypeMapper.insertUserErrorType(any())).thenAnswer(invocation -> {
            UserErrorType type = invocation.getArgument(0);
            type.setId(20L);
            return 1;
        });
        when(questionMapper.insertQuestion(any())).thenAnswer(invocation -> {
            Question question = invocation.getArgument(0);
            question.setId(500L);
            return 1;
        });
        Tag sourceTag = sceneTag();
        when(tagMapper.selectEnabledTagsByQuestionId(100L)).thenReturn(List.of(sourceTag));
        when(reviewService.createExpressionCard(eq(1L), eq(500L), eq(20L), any()))
                .thenReturn(reviewCard(30L, 20L));

        ReviewCardCreatedVO result = userAnswerService.createReviewCard(
                10L,
                new ReviewCardCreateRequest("练习更自然的移动表达", "明日の午後、公園を散歩します。", null, null)
        );

        assertThat(result.id()).isEqualTo(30L);
        assertThat(result.name()).isEqualTo("练习更自然的移动表达");
        ArgumentCaptor<Question> questionCaptor = ArgumentCaptor.forClass(Question.class);
        verify(questionMapper).insertQuestion(questionCaptor.capture());
        assertThat(questionCaptor.getValue().getQuestionType()).isEqualTo("TRANSLATION_ZH_TO_JA");
        assertThat(questionCaptor.getValue().getSourceText()).isEqualTo("我明天下午去公园散步。");
        assertThat(questionCaptor.getValue().getSourceType()).isEqualTo("REVIEW_DERIVED");
        ArgumentCaptor<QuestionAnswer> answerCaptor = ArgumentCaptor.forClass(QuestionAnswer.class);
        verify(questionAnswerMapper).insertQuestionAnswer(answerCaptor.capture());
        assertThat(answerCaptor.getValue().getAnswerText()).isEqualTo("明日の午後、公園を散歩します。");
        verify(questionTagMapper).insertQuestionTag(500L, sourceTag.getId());
        verify(eventPublisher, never()).publishEvent(any());
        ArgumentCaptor<UserErrorType> focusCaptor = ArgumentCaptor.forClass(UserErrorType.class);
        verify(userErrorTypeMapper).insertUserErrorType(focusCaptor.capture());
        assertThat(focusCaptor.getValue().getFocusType()).isEqualTo(ReviewFocusType.EXPRESSION);
        assertThat(focusCaptor.getValue().getErrorTypeId()).isNull();
        verify(userAnswerErrorMapper, never()).insertUserAnswerError(any());
        verify(reviewService, never()).recordPracticeError(any(), any(), any(), any(), any());
    }

    @Test
    void createReviewCardShouldSaveDistinctAlternativesWithoutOriginalExpression() {
        stubExpressionCardCreation();
        when(userAnswerMapper.selectActiveUserAnswerById(1L, 10L)).thenReturn(reviewedUserAnswer());

        userAnswerService.createReviewCard(10L, new ReviewCardCreateRequest(
                "散步的说法", "明日の午後、公園を散歩します。",
                List.of("明日の午後、公園を歩きます。", "明日の午後公園を歩きます", "明日の午後、公園を散歩します",
                        "明日の午後、公園に行きます！"),
                "明日の午後、公園に行きます。", null, null, null));

        ArgumentCaptor<QuestionAnswer> answerCaptor = ArgumentCaptor.forClass(QuestionAnswer.class);
        verify(questionAnswerMapper, times(2)).insertQuestionAnswer(answerCaptor.capture());
        assertThat(answerCaptor.getAllValues()).extracting(QuestionAnswer::getAnswerText)
                .containsExactly("明日の午後、公園を散歩します。", "明日の午後、公園を歩きます。");
        assertThat(answerCaptor.getAllValues()).extracting(QuestionAnswer::getAnswerType)
                .containsExactly("STANDARD", "REFERENCE");
        assertThat(answerCaptor.getAllValues()).extracting(QuestionAnswer::getPrimaryAnswer)
                .containsExactly(true, false);
        ArgumentCaptor<UserErrorType> focusCaptor = ArgumentCaptor.forClass(UserErrorType.class);
        verify(userErrorTypeMapper).insertUserErrorType(focusCaptor.capture());
        assertThat(focusCaptor.getValue().getOriginalExpression()).isEqualTo("明日の午後、公園に行きます。");
    }

    @Test
    void createReviewCardShouldReclassifyTagsWhenContextChanges() {
        stubExpressionCardCreation();
        when(userAnswerMapper.selectActiveUserAnswerById(1L, 10L)).thenReturn(reviewedUserAnswer());

        userAnswerService.createReviewCard(10L, new ReviewCardCreateRequest(
                "散步的说法", "明日の午後、公園を散歩いたします。", null, null, "在会议上向客户说明安排。", null, null));

        ArgumentCaptor<Question> questionCaptor = ArgumentCaptor.forClass(Question.class);
        verify(questionMapper).insertQuestion(questionCaptor.capture());
        assertThat(questionCaptor.getValue().getContextText()).isEqualTo("在会议上向客户说明安排。");
        verify(questionTagMapper, never()).insertQuestionTag(any(), any());
        verify(eventPublisher).publishEvent(new ReviewQuestionTagEnrichmentRequestedEvent(500L));
    }

    @Test
    void createReviewCardShouldUseEditedSourceTextAndKeepOriginalTags() {
        stubExpressionCardCreation();
        when(userAnswerMapper.selectActiveUserAnswerById(1L, 10L)).thenReturn(reviewedUserAnswer());
        Tag sourceTag = sceneTag();
        when(tagMapper.selectEnabledTagsByQuestionId(100L)).thenReturn(List.of(sourceTag));

        userAnswerService.createReviewCard(10L, new ReviewCardCreateRequest(
                "散步的说法", "公園を散歩する", null, " 去公园散步 "));

        ArgumentCaptor<Question> questionCaptor = ArgumentCaptor.forClass(Question.class);
        verify(questionMapper).insertQuestion(questionCaptor.capture());
        assertThat(questionCaptor.getValue().getSourceText()).isEqualTo("去公园散步");
        verify(questionTagMapper).insertQuestionTag(500L, sourceTag.getId());
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void createReviewCardShouldUseEditedArticleSegment() {
        stubExpressionCardCreation();
        when(userAnswerMapper.selectActiveUserAnswerById(1L, 10L)).thenReturn(reviewedUserAnswer());
        when(questionMapper.selectQuestionById(100L)).thenReturn(articleQuestion());

        userAnswerService.createReviewCard(10L, new ReviewCardCreateRequest(
                "表达愉快", "楽しく過ごしました。", 1, "我们过得很愉快。"));

        ArgumentCaptor<Question> questionCaptor = ArgumentCaptor.forClass(Question.class);
        verify(questionMapper).insertQuestion(questionCaptor.capture());
        assertThat(questionCaptor.getValue().getSourceText()).isEqualTo("我们过得很愉快。");
    }

    @Test
    void createReviewCardShouldRejectEditedSourceTextWithoutChinese() {
        when(userMapper.selectEnabledUserByCode("LOCAL_DEFAULT")).thenReturn(localUser());
        when(userAnswerMapper.selectActiveUserAnswerById(1L, 10L)).thenReturn(reviewedUserAnswer());

        assertThatThrownBy(() -> userAnswerService.createReviewCard(10L, new ReviewCardCreateRequest(
                "散步的说法", "公園を散歩する", null, "walk in the park")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("复习题中文必须包含中文");

        verify(userErrorTypeMapper, never()).insertUserErrorType(any());
    }

    @Test
    void createReviewCardShouldRejectTargetSameAsOriginalExpression() {
        when(userMapper.selectEnabledUserByCode("LOCAL_DEFAULT")).thenReturn(localUser());
        when(userAnswerMapper.selectActiveUserAnswerById(1L, 10L)).thenReturn(reviewedUserAnswer());

        assertThatThrownBy(() -> userAnswerService.createReviewCard(10L, new ReviewCardCreateRequest(
                "散步的说法", "公園を散歩します。", null, "公園を、散歩します", null, null, null)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不能与原来的说法相同");

        verify(userErrorTypeMapper, never()).insertUserErrorType(any());
    }

    @Test
    void createReviewCardShouldSupportReviewDerivedQuestionAnswer() {
        User user = localUser();
        UserAnswer answer = reviewedUserAnswer();
        Question reviewQuestion = shortQuestion();
        reviewQuestion.setSourceType("REVIEW_DERIVED");
        when(userMapper.selectEnabledUserByCode("LOCAL_DEFAULT")).thenReturn(user);
        when(userAnswerMapper.selectActiveUserAnswerById(1L, 10L)).thenReturn(answer);
        when(questionMapper.selectQuestionById(100L)).thenReturn(reviewQuestion);
        when(userErrorTypeMapper.insertUserErrorType(any())).thenAnswer(invocation -> {
            UserErrorType type = invocation.getArgument(0);
            type.setId(20L);
            return 1;
        });
        when(questionMapper.insertQuestion(any())).thenAnswer(invocation -> {
            Question question = invocation.getArgument(0);
            question.setId(500L);
            return 1;
        });
        when(reviewService.createExpressionCard(eq(1L), eq(500L), eq(20L), any()))
                .thenReturn(reviewCard(30L, 20L));

        userAnswerService.createReviewCard(
                10L,
                new ReviewCardCreateRequest("继续巩固移动表达", "明日の午後、公園を散歩します。", null, null)
        );

        ArgumentCaptor<Question> questionCaptor = ArgumentCaptor.forClass(Question.class);
        verify(questionMapper).insertQuestion(questionCaptor.capture());
        assertThat(questionCaptor.getValue().getSourceText()).isEqualTo("我明天下午去公园散步。");
        assertThat(questionCaptor.getValue().getSourceType()).isEqualTo("REVIEW_DERIVED");
    }

    @Test
    void createReviewCardShouldUseSelectedArticleSourceSegment() {
        User user = localUser();
        UserAnswer answer = reviewedUserAnswer();
        Question article = articleQuestion();
        when(userMapper.selectEnabledUserByCode("LOCAL_DEFAULT")).thenReturn(user);
        when(userAnswerMapper.selectActiveUserAnswerById(1L, 10L)).thenReturn(answer);
        when(questionMapper.selectQuestionById(100L)).thenReturn(article);
        when(userErrorTypeMapper.insertUserErrorType(any())).thenAnswer(invocation -> {
            UserErrorType type = invocation.getArgument(0);
            type.setId(20L);
            return 1;
        });
        when(questionMapper.insertQuestion(any())).thenAnswer(invocation -> {
            Question question = invocation.getArgument(0);
            question.setId(500L);
            return 1;
        });
        when(reviewService.createExpressionCard(eq(1L), eq(500L), eq(20L), any()))
                .thenReturn(reviewCard(30L, 20L));

        userAnswerService.createReviewCard(
                10L,
                new ReviewCardCreateRequest(
                        "练习逆接表达",
                        "天気はよくありませんでしたが、楽しく過ごしました。",
                        1,
                        null
                )
        );

        ArgumentCaptor<Question> questionCaptor = ArgumentCaptor.forClass(Question.class);
        verify(questionMapper).insertQuestion(questionCaptor.capture());
        assertThat(questionCaptor.getValue().getSourceText()).isEqualTo("天气不太好，但我们过得很愉快。");
        verify(eventPublisher).publishEvent(new ReviewQuestionTagEnrichmentRequestedEvent(500L));
        verify(questionTagMapper, never()).insertQuestionTag(eq(500L), any());
    }

    @Test
    void createReviewCardShouldRequireChineseSourceForCorrection() {
        User user = localUser();
        UserAnswer correction = reviewedUserAnswer();
        correction.setQuestionId(null);
        when(userMapper.selectEnabledUserByCode("LOCAL_DEFAULT")).thenReturn(user);
        when(userAnswerMapper.selectActiveUserAnswerById(1L, 10L)).thenReturn(correction);
        when(userErrorTypeMapper.insertUserErrorType(any())).thenAnswer(invocation -> {
            UserErrorType type = invocation.getArgument(0);
            type.setId(20L);
            return 1;
        });
        when(questionMapper.insertQuestion(any())).thenAnswer(invocation -> {
            Question question = invocation.getArgument(0);
            question.setId(500L);
            return 1;
        });
        when(reviewService.createExpressionCard(eq(1L), eq(500L), eq(20L), any()))
                .thenReturn(reviewCard(30L, 20L));

        userAnswerService.createReviewCard(
                10L,
                new ReviewCardCreateRequest("练习自然的目的地表达", "私は昨日、図書館へ行きました。", null, "我昨天去了图书馆。（读音：としょかん。）")
        );

        ArgumentCaptor<Question> questionCaptor = ArgumentCaptor.forClass(Question.class);
        verify(questionMapper).insertQuestion(questionCaptor.capture());
        assertThat(questionCaptor.getValue().getSourceText()).isEqualTo("我昨天去了图书馆。（读音：としょかん。）");
        assertThat(questionCaptor.getValue().getLevel()).isEqualTo("N3");
        assertThat(questionCaptor.getValue().getDifficulty()).isEqualTo(3);
        verify(eventPublisher).publishEvent(new ReviewQuestionTagEnrichmentRequestedEvent(500L));
    }

    @Test
    void createReviewCardShouldRejectInvalidArticleSegmentIndex() {
        User user = localUser();
        UserAnswer answer = reviewedUserAnswer();
        when(userMapper.selectEnabledUserByCode("LOCAL_DEFAULT")).thenReturn(user);
        when(userAnswerMapper.selectActiveUserAnswerById(1L, 10L)).thenReturn(answer);
        when(questionMapper.selectQuestionById(100L)).thenReturn(articleQuestion());

        assertThatThrownBy(() -> userAnswerService.createReviewCard(
                10L,
                new ReviewCardCreateRequest("练习自然表达", "自然な表現です。", 2, null)
        )).isInstanceOf(BusinessException.class)
                .hasMessageContaining("超出文章原句范围");

        verify(userErrorTypeMapper, never()).insertUserErrorType(any());
    }

    @Test
    void createReviewCardShouldRejectMissingArticleSegmentIndex() {
        User user = localUser();
        UserAnswer answer = reviewedUserAnswer();
        when(userMapper.selectEnabledUserByCode("LOCAL_DEFAULT")).thenReturn(user);
        when(userAnswerMapper.selectActiveUserAnswerById(1L, 10L)).thenReturn(answer);
        when(questionMapper.selectQuestionById(100L)).thenReturn(articleQuestion());

        assertThatThrownBy(() -> userAnswerService.createReviewCard(
                10L,
                new ReviewCardCreateRequest("练习自然表达", "自然な表現です。", null, null)
        )).isInstanceOf(BusinessException.class)
                .hasMessageContaining("必须选择中文原句");

        verify(userErrorTypeMapper, never()).insertUserErrorType(any());
    }

    @Test
    void createReviewCardShouldRejectInvalidCorrectionSourceText() {
        User user = localUser();
        UserAnswer correction = reviewedUserAnswer();
        correction.setQuestionId(null);
        when(userMapper.selectEnabledUserByCode("LOCAL_DEFAULT")).thenReturn(user);
        when(userAnswerMapper.selectActiveUserAnswerById(1L, 10L)).thenReturn(correction);

        assertThatThrownBy(() -> userAnswerService.createReviewCard(
                10L,
                new ReviewCardCreateRequest("练习自然表达", "自然な表現です。", null, "ありがとう")
        )).isInstanceOf(BusinessException.class)
                .hasMessageContaining("复习题中文必须包含中文");

        verify(userErrorTypeMapper, never()).insertUserErrorType(any());
    }

    @Test
    void createReviewCardShouldRequireOwnedReviewedAnswer() {
        User user = localUser();
        when(userMapper.selectEnabledUserByCode("LOCAL_DEFAULT")).thenReturn(user);
        when(userAnswerMapper.selectActiveUserAnswerById(1L, 10L)).thenReturn(null);

        assertThatThrownBy(() -> userAnswerService.createReviewCard(
                10L,
                new ReviewCardCreateRequest("练习自然表达", "自然な表現です。", null, null)
        )).isInstanceOf(BusinessException.class)
                .hasMessageContaining("作答记录不存在");

        verify(userAnswerMapper).selectActiveUserAnswerById(1L, 10L);
        verify(questionMapper, never()).insertQuestion(any());
    }

    @Test
    void createReviewCardShouldRejectUnreviewedAnswer() {
        User user = localUser();
        UserAnswer answer = reviewedUserAnswer();
        answer.setAnswerStatus("SUBMITTED");
        when(userMapper.selectEnabledUserByCode("LOCAL_DEFAULT")).thenReturn(user);
        when(userAnswerMapper.selectActiveUserAnswerById(1L, 10L)).thenReturn(answer);

        assertThatThrownBy(() -> userAnswerService.createReviewCard(
                10L,
                new ReviewCardCreateRequest("练习自然表达", "自然な表現です。", null, null)
        )).isInstanceOf(BusinessException.class)
                .hasMessageContaining("仅已评分的作答");

        verify(questionMapper, never()).insertQuestion(any());
    }

    @Test
    void createReviewCardShouldRejectDuplicateName() {
        User user = localUser();
        UserAnswer answer = reviewedUserAnswer();
        when(userMapper.selectEnabledUserByCode("LOCAL_DEFAULT")).thenReturn(user);
        when(userAnswerMapper.selectActiveUserAnswerById(1L, 10L)).thenReturn(answer);
        when(userErrorTypeMapper.existsActiveExpressionByName(1L, "ZH_TO_JA", "练习自然表达")).thenReturn(true);

        assertThatThrownBy(() -> userAnswerService.createReviewCard(
                10L,
                new ReviewCardCreateRequest("练习自然表达", "自然な表現です。", null, null)
        )).isInstanceOf(BusinessException.class)
                .hasMessageContaining("同名复习卡片已存在");

        verify(userErrorTypeMapper, never()).insertUserErrorType(any());
    }

    @Test
    void createReviewCardShouldRollbackTransactionWhenCardCreationFails() {
        User user = localUser();
        UserAnswer answer = reviewedUserAnswer();
        when(userMapper.selectEnabledUserByCode("LOCAL_DEFAULT")).thenReturn(user);
        when(userAnswerMapper.selectActiveUserAnswerById(1L, 10L)).thenReturn(answer);
        when(userErrorTypeMapper.insertUserErrorType(any())).thenAnswer(invocation -> {
            UserErrorType type = invocation.getArgument(0);
            type.setId(20L);
            return 1;
        });
        when(questionMapper.insertQuestion(any())).thenAnswer(invocation -> {
            Question question = invocation.getArgument(0);
            question.setId(500L);
            return 1;
        });
        when(reviewService.createExpressionCard(eq(1L), eq(500L), eq(20L), any()))
                .thenThrow(new BusinessException(ErrorCode.BUSINESS_ERROR, "卡片创建失败"));

        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        TransactionStatus transactionStatus = mock(TransactionStatus.class);
        when(transactionManager.getTransaction(any())).thenReturn(transactionStatus);
        ProxyFactory proxyFactory = new ProxyFactory(userAnswerService);
        proxyFactory.addAdvice(new TransactionInterceptor(
                transactionManager,
                new AnnotationTransactionAttributeSource()
        ));
        UserAnswerService transactionalService = (UserAnswerService) proxyFactory.getProxy();

        assertThatThrownBy(() -> transactionalService.createReviewCard(
                10L,
                new ReviewCardCreateRequest("练习自然表达", "自然な表現です。", null, null)
        )).isInstanceOf(BusinessException.class)
                .hasMessageContaining("卡片创建失败");

        verify(transactionManager).rollback(transactionStatus);
        verify(transactionManager, never()).commit(transactionStatus);
    }

    private void stubExpressionCardCreation() {
        when(userMapper.selectEnabledUserByCode("LOCAL_DEFAULT")).thenReturn(localUser());
        when(userErrorTypeMapper.insertUserErrorType(any())).thenAnswer(invocation -> {
            invocation.<UserErrorType>getArgument(0).setId(20L);
            return 1;
        });
        when(questionMapper.insertQuestion(any())).thenAnswer(invocation -> {
            invocation.<Question>getArgument(0).setId(500L);
            return 1;
        });
        when(reviewService.createExpressionCard(eq(1L), eq(500L), eq(20L), any())).thenReturn(reviewCard(30L, 20L));
    }

    private User localUser() {
        User user = new User();
        user.setId(1L);
        user.setUserCode("LOCAL_DEFAULT");
        user.setNickname("本地用户");
        user.setUserType("LOCAL");
        user.setEnabled(true);
        user.setDeleted(false);
        return user;
    }

    private UserAnswerListItemRow userAnswerRow() {
        UserAnswerListItemRow row = new UserAnswerListItemRow();
        row.setId(10L);
        row.setQuestionId(100L);
        row.setQuestionType("TRANSLATION_ZH_TO_JA");
        row.setSourceText("我明天下午要去银行办理转账。");
        row.setLevel("N4");
        row.setDifficulty(3);
        row.setAnswerText("明日の午後、銀行へ振り込みに行きます。");
        row.setAnswerStatus("REVIEWED");
        row.setGrammarVocabularyScore(90);
        row.setNaturalFluencyScore(85);
        row.setScenarioAdaptationScore(88);
        row.setInformationCompletenessScore(92);
        row.setTotalScore(new BigDecimal("88.75"));
        row.setCreatedAt(LocalDateTime.of(2026, 8, 1, 10, 30));
        row.setUpdatedAt(LocalDateTime.of(2026, 8, 1, 10, 30, 5));
        return row;
    }

    private UserAnswerDetailRow userAnswerDetailRow() {
        UserAnswerDetailRow row = new UserAnswerDetailRow();
        row.setId(10L);
        row.setQuestionId(100L);
        row.setQuestionType("TRANSLATION_ZH_TO_JA");
        row.setSourceText("我明天下午要去银行办理转账。");
        row.setContextText("银行柜台场景。");
        row.setLevel("N4");
        row.setDifficulty(3);
        row.setGrammarPoint("に行きます");
        row.setAnswerText("明日の午後、銀行へ振り込みに行きます。");
        row.setAnswerStatus("REVIEWED");
        row.setGrammarVocabularyScore(90);
        row.setNaturalFluencyScore(85);
        row.setScenarioAdaptationScore(88);
        row.setInformationCompletenessScore(92);
        row.setTotalScore(new BigDecimal("88.75"));
        row.setOverallComment("整体表达自然，信息完整。");
        row.setCreatedAt(LocalDateTime.of(2026, 8, 1, 10, 30));
        row.setUpdatedAt(LocalDateTime.of(2026, 8, 1, 10, 30, 5));
        return row;
    }

    private UserAnswer reviewedUserAnswer() {
        UserAnswer answer = new UserAnswer();
        answer.setId(10L);
        answer.setUserId(1L);
        answer.setQuestionId(100L);
        answer.setAnswerText("明日の午後、公園で散歩します");
        answer.setAnswerStatus("REVIEWED");
        answer.setDeleted(false);
        return answer;
    }

    private Question shortQuestion() {
        Question question = new Question();
        question.setId(100L);
        question.setQuestionType("TRANSLATION_ZH_TO_JA");
        question.setSourceText("我明天下午去公园散步。");
        return question;
    }

    private Question articleQuestion() {
        Question question = shortQuestion();
        question.setQuestionType("TRANSLATION_ZH_TO_JA_ARTICLE");
        question.setSourceText("上周，我和朋友去了京都旅行。\n\n天气不太好，但我们过得很愉快。");
        question.setContextText("AI 原创叙事文。");
        question.setLevel("N3");
        question.setDifficulty(3);
        question.setGrammarPoint("篇章衔接");
        question.setSpoken(false);
        question.setBusiness(false);
        question.setExam(false);
        return question;
    }

    private ErrorType enabledLeafErrorType(Long id) {
        ErrorType errorType = new ErrorType();
        errorType.setId(id);
        errorType.setParentId(1L);
        errorType.setTypeLevel(2);
        errorType.setCode("PARTICLE");
        errorType.setName("助词错误");
        errorType.setEnabled(true);
        errorType.setDeleted(false);
        return errorType;
    }

    private ReviewCard reviewCard(Long id, Long userErrorTypeId) {
        ReviewCard card = new ReviewCard();
        card.setId(id);
        card.setUserId(1L);
        card.setUserErrorTypeId(userErrorTypeId);
        card.setStatus("ACTIVE");
        card.setDueAt(LocalDateTime.of(2026, 8, 18, 7, 0));
        return card;
    }

    private Tag sceneTag() {
        Tag tag = new Tag();
        tag.setId(20L);
        tag.setTagType("SCENE");
        tag.setCode("BANK");
        tag.setName("银行");
        tag.setDescription("银行业务场景");
        tag.setSortOrder(1);
        return tag;
    }

    private Tag functionTag() {
        Tag tag = new Tag();
        tag.setId(21L);
        tag.setTagType("FUNCTION");
        tag.setCode("FUNCTION_REQUEST");
        tag.setName("请求");
        tag.setDescription("提出请求");
        tag.setSortOrder(1);
        return tag;
    }

    private QuestionAnswer questionAnswer(
            Long id,
            String answerType,
            boolean primaryAnswer,
            String answerText,
            int sortOrder
    ) {
        QuestionAnswer answer = new QuestionAnswer();
        answer.setId(id);
        answer.setQuestionId(100L);
        answer.setAnswerType(answerType);
        answer.setPrimaryAnswer(primaryAnswer);
        answer.setAnswerText(answerText);
        answer.setSortOrder(sortOrder);
        return answer;
    }
}
