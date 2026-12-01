package com.sazare.service.answer;

import com.sazare.common.TranslationDirection;
import com.sazare.dto.ReviewCardCreateRequest;
import com.sazare.entity.ErrorType;
import com.sazare.entity.Question;
import com.sazare.entity.ReviewCard;
import com.sazare.entity.User;
import com.sazare.entity.UserAnswer;
import com.sazare.entity.UserAnswerError;
import com.sazare.entity.UserErrorType;
import com.sazare.exception.BusinessException;
import com.sazare.exception.ErrorCode;
import com.sazare.mapper.ErrorTypeMapper;
import com.sazare.mapper.QuestionMapper;
import com.sazare.mapper.UserAnswerErrorMapper;
import com.sazare.mapper.UserErrorTypeMapper;
import com.sazare.service.ReviewService;
import com.sazare.vo.ReviewCardCreatedVO;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.regex.Pattern;

import static com.sazare.util.LanguageTextUtils.splitParagraphs;

/**
 * 用户基于某次作答手动创建复习卡片：以用户指定的复习重点建立错误类型，并生成对应的复习题。
 * 调用方负责提供事务。
 */
@Service
public class CustomReviewCardService {

    private static final String USER_ERROR_TYPE_STATUS_ACTIVE = "ACTIVE";
    private static final String DEFAULT_CORRECTION_REVIEW_LEVEL = "N3";
    private static final int DEFAULT_CORRECTION_REVIEW_DIFFICULTY = 3;
    private static final int REVIEW_SOURCE_TEXT_MAX_LENGTH = 1000;
    private static final String CUSTOM_REVIEW_ERROR_TYPE_CODE = "UNNATURAL_EXPRESSION";
    private static final String CUSTOM_REVIEW_TYPE_DESCRIPTION = "用户自定义复习重点。";
    private static final Pattern JAPANESE_KANA_PATTERN = Pattern.compile("[\\p{IsHiragana}\\p{IsKatakana}]");
    private static final Pattern HAN_PATTERN = Pattern.compile("\\p{IsHan}");

    private final QuestionMapper questionMapper;
    private final ErrorTypeMapper errorTypeMapper;
    private final UserErrorTypeMapper userErrorTypeMapper;
    private final UserAnswerErrorMapper userAnswerErrorMapper;
    private final PracticeReviewQuestionWriter reviewQuestionWriter;
    private final ReviewService reviewService;

    public CustomReviewCardService(
            QuestionMapper questionMapper,
            ErrorTypeMapper errorTypeMapper,
            UserErrorTypeMapper userErrorTypeMapper,
            UserAnswerErrorMapper userAnswerErrorMapper,
            PracticeReviewQuestionWriter reviewQuestionWriter,
            ReviewService reviewService
    ) {
        this.questionMapper = questionMapper;
        this.errorTypeMapper = errorTypeMapper;
        this.userErrorTypeMapper = userErrorTypeMapper;
        this.userAnswerErrorMapper = userAnswerErrorMapper;
        this.reviewQuestionWriter = reviewQuestionWriter;
        this.reviewService = reviewService;
    }

    public ReviewCardCreatedVO create(User user, UserAnswer userAnswer, ReviewCardCreateRequest request) {
        String name = request.name().trim();
        String targetExpression = request.targetExpression().trim();
        if (!JAPANESE_KANA_PATTERN.matcher(targetExpression).find()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "目标日语表达必须包含日语假名");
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

        ErrorType errorType = errorTypeMapper.selectEnabledLeafByCode(CUSTOM_REVIEW_ERROR_TYPE_CODE);
        if (errorType == null) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "自定义复习卡片分类不可用");
        }
        UserErrorType existing = userErrorTypeMapper.selectActiveByUserIdAndErrorTypeIdAndName(
                user.getId(), errorType.getId(), learningMode, name);
        if (existing != null) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "同名复习卡片已存在，请使用其他复习重点");
        }

        LocalDateTime now = LocalDateTime.now();
        UserErrorType userErrorType = saveUserErrorType(user.getId(), errorType.getId(), learningMode, name, now);
        saveReviewItem(user, userAnswer, errorType, userErrorType, reviewSourceText, name, targetExpression,
                request.severity(), now);

        Long reviewQuestionId = createReviewQuestion(
                sourceQuestion, learningMode, reviewSourceText, targetExpression, name, now);
        ReviewCard card = reviewService.recordPracticeError(
                user.getId(), userAnswer.getId(), reviewQuestionId, userErrorType.getId(), now);
        return new ReviewCardCreatedVO(card.getId(), name, card.getStatus(), card.getDueAt());
    }

    /**
     * 复习题原文来源：纯日语纠错取用户填写的文本，文章题取用户选择的原句，短句题沿用原题。
     */
    private String resolveReviewSource(
            Question question,
            String learningMode,
            ReviewCardCreateRequest request
    ) {
        if (question == null) {
            String sourceText = requireText(request.reviewSourceText(), "纯日语纠错必须填写复习题中文");
            TranslationDirection direction = TranslationDirection.fromLearningMode(learningMode);
            boolean invalidLanguage = direction == TranslationDirection.ZH_TO_JA
                    ? !HAN_PATTERN.matcher(sourceText).find()
                    : HAN_PATTERN.matcher(sourceText).find();
            if (sourceText.length() > REVIEW_SOURCE_TEXT_MAX_LENGTH || invalidLanguage) {
                String message = direction == TranslationDirection.ZH_TO_JA
                        ? "纯日语纠错的复习题中文文本必须包含中文"
                        : "复习题英文必须是英文且不能包含中文";
                throw new BusinessException(ErrorCode.PARAM_ERROR, message);
            }
            return sourceText;
        }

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

    private UserErrorType saveUserErrorType(
            Long userId,
            Long errorTypeId,
            String learningMode,
            String name,
            LocalDateTime now
    ) {
        UserErrorType userErrorType = new UserErrorType();
        userErrorType.setUserId(userId);
        userErrorType.setErrorTypeId(errorTypeId);
        userErrorType.setLearningMode(learningMode);
        userErrorType.setName(name);
        userErrorType.setDescription(CUSTOM_REVIEW_TYPE_DESCRIPTION);
        userErrorType.setStatus(USER_ERROR_TYPE_STATUS_ACTIVE);
        userErrorType.setCreatedAt(now);
        userErrorType.setUpdatedAt(now);
        userErrorTypeMapper.insertUserErrorType(userErrorType);
        return userErrorType;
    }

    private void saveReviewItem(
            User user,
            UserAnswer userAnswer,
            ErrorType errorType,
            UserErrorType userErrorType,
            String reviewSourceText,
            String name,
            String targetExpression,
            String severity,
            LocalDateTime now
    ) {
        UserAnswerError reviewItem = new UserAnswerError();
        reviewItem.setUserAnswerId(userAnswer.getId());
        reviewItem.setUserId(user.getId());
        reviewItem.setQuestionId(userAnswer.getQuestionId());
        reviewItem.setErrorTypeId(errorType.getId());
        reviewItem.setUserErrorTypeId(userErrorType.getId());
        reviewItem.setOriginalText(reviewSourceText);
        reviewItem.setIssue(name);
        reviewItem.setSuggestion(targetExpression);
        reviewItem.setSeverity(severity);
        reviewItem.setSortOrder(0);
        reviewItem.setCreatedAt(now);
        reviewItem.setUpdatedAt(now);
        userAnswerErrorMapper.insertUserAnswerError(reviewItem);
    }

    /**
     * 短句原题的标签可以直接沿用；纯日语纠错与文章拆句没有可靠标签，交给 AI 补全。
     */
    private Long createReviewQuestion(
            Question sourceQuestion,
            String learningMode,
            String sourceText,
            String targetExpression,
            String reviewFocus,
            LocalDateTime now
    ) {
        boolean requiresTagEnrichment = sourceQuestion == null
                || TranslationDirection.fromQuestionType(sourceQuestion.getQuestionType())
                .isArticle(sourceQuestion.getQuestionType());
        Question question = new Question();
        question.setQuestionType(sourceQuestion == null
                ? TranslationDirection.fromLearningMode(learningMode).shortQuestionType()
                : TranslationDirection.fromQuestionType(sourceQuestion.getQuestionType()).shortQuestionType());
        question.setSourceText(sourceText);
        question.setContextText(reviewContext(sourceQuestion));
        question.setLevel(sourceQuestion == null || sourceQuestion.getLevel() == null
                ? DEFAULT_CORRECTION_REVIEW_LEVEL : sourceQuestion.getLevel());
        question.setDifficulty(sourceQuestion == null || sourceQuestion.getDifficulty() == null
                ? DEFAULT_CORRECTION_REVIEW_DIFFICULTY : sourceQuestion.getDifficulty());
        question.setGrammarPoint(reviewFocus);
        question.setSpoken(sourceQuestion != null && Boolean.TRUE.equals(sourceQuestion.getSpoken()));
        question.setBusiness(sourceQuestion != null && Boolean.TRUE.equals(sourceQuestion.getBusiness()));
        question.setExam(sourceQuestion != null && Boolean.TRUE.equals(sourceQuestion.getExam()));
        return reviewQuestionWriter.save(
                question, targetExpression, requiresTagEnrichment ? null : sourceQuestion, now);
    }

    private String reviewContext(Question sourceQuestion) {
        if (sourceQuestion == null) {
            return "日语纠错自定义复习";
        }
        String context = sourceQuestion.getContextText();
        return context == null || context.isBlank()
                ? "自定义复习卡片"
                : context.trim() + "（自定义复习卡片）";
    }

    private String requireText(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, message);
        }
        return value.trim();
    }
}
