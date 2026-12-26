package com.sazare.service.answer;

import com.sazare.common.ReviewFocusType;
import com.sazare.common.TranslationDirection;
import com.sazare.dto.ReviewCardCreateRequest;
import com.sazare.entity.Question;
import com.sazare.entity.ReviewCard;
import com.sazare.entity.User;
import com.sazare.entity.UserAnswer;
import com.sazare.entity.UserErrorType;
import com.sazare.exception.BusinessException;
import com.sazare.exception.ErrorCode;
import com.sazare.mapper.QuestionMapper;
import com.sazare.mapper.UserErrorTypeMapper;
import com.sazare.service.ReviewService;
import com.sazare.vo.ReviewCardCreatedVO;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static com.sazare.util.LanguageTextUtils.isSameExpression;
import static com.sazare.util.LanguageTextUtils.splitParagraphs;

/**
 * 用户基于某次作答创建表达卡片：记录希望掌握的说法，并生成对应的复习题。
 * 调用方负责提供事务。
 */
@Service
public class CustomReviewCardService {

    private static final String USER_ERROR_TYPE_STATUS_ACTIVE = "ACTIVE";
    private static final String DEFAULT_CORRECTION_REVIEW_LEVEL = "N3";
    private static final int DEFAULT_CORRECTION_REVIEW_DIFFICULTY = 3;
    private static final String UNSPECIFIED_CONTEXT = "未指定具体语境。";
    private static final String UNSPECIFIED_CONTEXT_EN = "No specific context.";
    private static final Pattern JAPANESE_KANA_PATTERN = Pattern.compile("[\\p{IsHiragana}\\p{IsKatakana}]");
    private static final Pattern HAN_PATTERN = Pattern.compile("\\p{IsHan}");

    private final QuestionMapper questionMapper;
    private final UserErrorTypeMapper userErrorTypeMapper;
    private final PracticeReviewQuestionWriter reviewQuestionWriter;
    private final ReviewService reviewService;

    public CustomReviewCardService(
            QuestionMapper questionMapper,
            UserErrorTypeMapper userErrorTypeMapper,
            PracticeReviewQuestionWriter reviewQuestionWriter,
            ReviewService reviewService
    ) {
        this.questionMapper = questionMapper;
        this.userErrorTypeMapper = userErrorTypeMapper;
        this.reviewQuestionWriter = reviewQuestionWriter;
        this.reviewService = reviewService;
    }

    public ReviewCardCreatedVO create(User user, UserAnswer userAnswer, ReviewCardCreateRequest request) {
        String name = request.name().trim();
        String targetExpression = request.targetExpression().trim();
        if (!JAPANESE_KANA_PATTERN.matcher(targetExpression).find()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "目标日语表达必须包含日语假名");
        }
        String originalExpression = trimToNull(request.originalExpression());
        if (isSameExpression(targetExpression, originalExpression)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "目标日语表达不能与原来的说法相同");
        }

        Question sourceQuestion = userAnswer.getQuestionId() == null
                ? null
                : questionMapper.selectQuestionById(userAnswer.getQuestionId());
        if (userAnswer.getQuestionId() != null && sourceQuestion == null) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "作答对应题目不存在");
        }
        String learningMode = sourceQuestion == null
                ? TranslationDirection.fromLearningMode(userAnswer.getLearningMode()).learningMode()
                : TranslationDirection.fromQuestionType(sourceQuestion.getQuestionType()).learningMode();
        String reviewSourceText = resolveReviewSource(sourceQuestion, learningMode, request);

        if (userErrorTypeMapper.existsActiveExpressionByName(user.getId(), learningMode, name)) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "同名复习卡片已存在，请使用其他复习重点");
        }

        LocalDateTime now = LocalDateTime.now();
        UserErrorType focus = saveExpressionFocus(user.getId(), learningMode, name, originalExpression, now);
        Long reviewQuestionId = createReviewQuestion(
                sourceQuestion, learningMode, reviewSourceText, trimToNull(request.contextText()), name,
                targetExpression, distinctAlternatives(request, targetExpression, originalExpression), now);
        ReviewCard card = reviewService.createExpressionCard(user.getId(), reviewQuestionId, focus.getId(), now);
        return new ReviewCardCreatedVO(card.getId(), name, card.getStatus(), card.getDueAt());
    }

    /**
     * 参考答案会参与复习评分，不能包含原来的说法，否则写回原说法也会被当成正确答案。
     */
    private List<String> distinctAlternatives(
            ReviewCardCreateRequest request,
            String targetExpression,
            String originalExpression
    ) {
        List<String> alternatives = new ArrayList<>();
        for (String candidate : request.alternativeExpressions()) {
            String expression = candidate.trim();
            if (!isSameExpression(expression, targetExpression)
                    && !isSameExpression(expression, originalExpression)
                    && alternatives.stream().noneMatch(saved -> isSameExpression(saved, expression))) {
                alternatives.add(expression);
            }
        }
        return alternatives;
    }

    /**
     * 想掌握的说法可能只对应原句的一部分，因此优先使用用户填写的题面；未填写时沿用原题，纯日语纠错没有原题，必须填写。
     */
    private String resolveReviewSource(
            Question question,
            String learningMode,
            ReviewCardCreateRequest request
    ) {
        String customSourceText = trimToNull(request.reviewSourceText());
        if (question == null) {
            return requireSourceLanguage(
                    requireText(customSourceText, "纯日语纠错必须填写复习题中文"), learningMode);
        }
        String originalSourceText = resolveOriginalSource(question, request);
        return customSourceText == null
                ? originalSourceText
                : requireSourceLanguage(customSourceText, learningMode);
    }

    private String requireSourceLanguage(String sourceText, String learningMode) {
        TranslationDirection direction = TranslationDirection.fromLearningMode(learningMode);
        boolean containsHan = HAN_PATTERN.matcher(sourceText).find();
        if (direction == TranslationDirection.ZH_TO_JA && !containsHan) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "复习题中文必须包含中文");
        }
        if (direction == TranslationDirection.EN_TO_JA && containsHan) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "复习题英文必须是英文且不能包含中文");
        }
        return sourceText;
    }

    private String resolveOriginalSource(Question question, ReviewCardCreateRequest request) {
        TranslationDirection direction = TranslationDirection.fromQuestionType(question.getQuestionType());
        if (direction.isArticle(question.getQuestionType())) {
            if (request.sourceSegmentIndex() == null) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "文章复习卡片必须选择中文原句");
            }
            List<String> segments = splitParagraphs(question.getSourceText());
            int index = request.sourceSegmentIndex();
            if (index >= segments.size()) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "sourceSegmentIndex 超出文章原句范围");
            }
            return segments.get(index);
        }
        if (!direction.shortQuestionType().equals(question.getQuestionType())) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "当前题型不支持自定义复习卡片");
        }
        return requireText(question.getSourceText(), "题目中文原文不能为空");
    }

    private UserErrorType saveExpressionFocus(
            Long userId,
            String learningMode,
            String name,
            String originalExpression,
            LocalDateTime now
    ) {
        UserErrorType focus = new UserErrorType();
        focus.setUserId(userId);
        focus.setFocusType(ReviewFocusType.EXPRESSION);
        focus.setLearningMode(learningMode);
        focus.setName(name);
        focus.setOriginalExpression(originalExpression);
        focus.setStatus(USER_ERROR_TYPE_STATUS_ACTIVE);
        focus.setCreatedAt(now);
        focus.setUpdatedAt(now);
        userErrorTypeMapper.insertUserErrorType(focus);
        return focus;
    }

    /**
     * 短句沿用原题语境时可以直接复制标签；更换语境、纯日语纠错与文章拆句没有可靠标签，交给 AI 补全。
     */
    private Long createReviewQuestion(
            Question sourceQuestion,
            String learningMode,
            String sourceText,
            String customContext,
            String reviewFocus,
            String targetExpression,
            List<String> alternatives,
            LocalDateTime now
    ) {
        boolean contextChanged = sourceQuestion != null && customContext != null
                && !customContext.equals(trimToNull(sourceQuestion.getContextText()));
        boolean requiresTagEnrichment = sourceQuestion == null
                || contextChanged
                || TranslationDirection.fromQuestionType(sourceQuestion.getQuestionType())
                .isArticle(sourceQuestion.getQuestionType());
        Question question = new Question();
        question.setQuestionType(sourceQuestion == null
                ? TranslationDirection.fromLearningMode(learningMode).shortQuestionType()
                : TranslationDirection.fromQuestionType(sourceQuestion.getQuestionType()).shortQuestionType());
        question.setSourceText(sourceText);
        question.setContextText(resolveContext(sourceQuestion, learningMode, customContext));
        question.setLevel(sourceQuestion == null || sourceQuestion.getLevel() == null
                ? DEFAULT_CORRECTION_REVIEW_LEVEL : sourceQuestion.getLevel());
        question.setDifficulty(sourceQuestion == null || sourceQuestion.getDifficulty() == null
                ? DEFAULT_CORRECTION_REVIEW_DIFFICULTY : sourceQuestion.getDifficulty());
        question.setGrammarPoint(reviewFocus);
        question.setSpoken(sourceQuestion != null && Boolean.TRUE.equals(sourceQuestion.getSpoken()));
        question.setBusiness(sourceQuestion != null && Boolean.TRUE.equals(sourceQuestion.getBusiness()));
        question.setExam(sourceQuestion != null && Boolean.TRUE.equals(sourceQuestion.getExam()));
        return reviewQuestionWriter.save(
                question, targetExpression, alternatives, requiresTagEnrichment ? null : sourceQuestion, now);
    }

    private String resolveContext(Question sourceQuestion, String learningMode, String customContext) {
        if (customContext != null) {
            return customContext;
        }
        String sourceContext = sourceQuestion == null ? null : trimToNull(sourceQuestion.getContextText());
        return sourceContext != null
                ? sourceContext
                : TranslationDirection.fromLearningMode(learningMode)
                        .displayText(UNSPECIFIED_CONTEXT, UNSPECIFIED_CONTEXT_EN);
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String requireText(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, message);
        }
        return value.trim();
    }
}
