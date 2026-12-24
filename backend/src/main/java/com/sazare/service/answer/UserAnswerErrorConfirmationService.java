package com.sazare.service.answer;

import com.sazare.common.ReviewFocusType;
import com.sazare.common.TranslationDirection;
import com.sazare.dto.UserAnswerErrorConfirmItemRequest;
import com.sazare.dto.UserAnswerErrorConfirmRequest;
import com.sazare.entity.Question;
import com.sazare.entity.QuestionAnswer;
import com.sazare.entity.User;
import com.sazare.entity.UserAnswer;
import com.sazare.entity.UserAnswerError;
import com.sazare.entity.UserErrorType;
import com.sazare.exception.BusinessException;
import com.sazare.exception.ErrorCode;
import com.sazare.mapper.QuestionAnswerMapper;
import com.sazare.mapper.QuestionMapper;
import com.sazare.mapper.UserAnswerErrorMapper;
import com.sazare.mapper.UserErrorTypeMapper;
import com.sazare.service.ReviewService;
import com.sazare.vo.UserAnswerErrorVO;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.sazare.util.LanguageTextUtils.splitParagraphs;

/**
 * 确认作答中的错误：归入用户错误类型，并按题型把错误转成复习题记入复习卡片。
 * <ul>
 *     <li>短句题：直接以原题复习；</li>
 *     <li>文章题：按错误所在句子拆出单句复习题；</li>
 *     <li>纯日语纠错（无题目）：以用户填写的复习原文生成复习题。</li>
 * </ul>
 * 调用方负责提供事务。
 */
@Service
public class UserAnswerErrorConfirmationService {

    private static final String USER_ERROR_TYPE_STATUS_ACTIVE = "ACTIVE";
    private static final String CONFIRM_MODE_NEW = "NEW_USER_ERROR_TYPE";
    private static final String CONFIRM_MODE_EXISTING = "EXISTING_USER_ERROR_TYPE";
    private static final String DEFAULT_CORRECTION_REVIEW_LEVEL = "N3";
    private static final int DEFAULT_CORRECTION_REVIEW_DIFFICULTY = 3;

    private final QuestionMapper questionMapper;
    private final QuestionAnswerMapper questionAnswerMapper;
    private final UserErrorTypeMapper userErrorTypeMapper;
    private final UserAnswerErrorMapper userAnswerErrorMapper;
    private final PracticeReviewQuestionWriter reviewQuestionWriter;
    private final ReviewService reviewService;

    public UserAnswerErrorConfirmationService(
            QuestionMapper questionMapper,
            QuestionAnswerMapper questionAnswerMapper,
            UserErrorTypeMapper userErrorTypeMapper,
            UserAnswerErrorMapper userAnswerErrorMapper,
            PracticeReviewQuestionWriter reviewQuestionWriter,
            ReviewService reviewService
    ) {
        this.questionMapper = questionMapper;
        this.questionAnswerMapper = questionAnswerMapper;
        this.userErrorTypeMapper = userErrorTypeMapper;
        this.userAnswerErrorMapper = userAnswerErrorMapper;
        this.reviewQuestionWriter = reviewQuestionWriter;
        this.reviewService = reviewService;
    }

    public List<UserAnswerErrorVO> confirm(User user, UserAnswer userAnswer, UserAnswerErrorConfirmRequest request) {
        LocalDateTime now = LocalDateTime.now();
        if (userAnswer.getQuestionId() == null) {
            List<SavedCorrectionError> savedErrors = request.errors().stream()
                    .map(item -> new SavedCorrectionError(
                            saveConfirmedError(user, userAnswer, item, now),
                            item.reviewSourceText().trim()))
                    .toList();
            recordCorrectionReviewQuestions(user, userAnswer, savedErrors, now);
            return savedErrors.stream().map(SavedCorrectionError::error).toList();
        }

        Question question = questionMapper.selectQuestionById(userAnswer.getQuestionId());
        if (question == null) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "作答对应题目不存在");
        }

        List<UserAnswerErrorVO> savedErrors = request.errors().stream()
                .map(item -> saveConfirmedError(user, userAnswer, item, now))
                .toList();
        if (TranslationDirection.fromQuestionType(question.getQuestionType()).isArticle(question.getQuestionType())) {
            recordArticleReviewQuestions(user, userAnswer, question, savedErrors, now);
            return savedErrors;
        }
        savedErrors.stream()
                .map(UserAnswerErrorVO::userErrorTypeId)
                .distinct()
                .sorted()
                .forEach(userErrorTypeId -> reviewService.recordPracticeError(
                        user.getId(), userAnswer.getId(), userAnswer.getQuestionId(), userErrorTypeId, now));
        return savedErrors;
    }

    private UserAnswerErrorVO saveConfirmedError(
            User user,
            UserAnswer userAnswer,
            UserAnswerErrorConfirmItemRequest request,
            LocalDateTime now
    ) {
        ResolvedUserErrorType resolvedType = resolveUserErrorType(
                user.getId(), userAnswer.getLearningMode(), request, now);
        UserAnswerError error = new UserAnswerError();
        error.setUserAnswerId(userAnswer.getId());
        error.setUserId(user.getId());
        error.setQuestionId(userAnswer.getQuestionId());
        error.setErrorTypeId(resolvedType.errorTypeId());
        error.setUserErrorTypeId(resolvedType.userErrorTypeId());
        error.setOriginalText(request.originalText().trim());
        error.setIssue(request.issue().trim());
        error.setSuggestion(request.suggestion().trim());
        error.setSeverity(request.severity());
        error.setSortOrder(request.sortOrder());
        error.setCreatedAt(now);
        error.setUpdatedAt(now);
        userAnswerErrorMapper.insertUserAnswerError(error);
        return toUserAnswerErrorVO(error);
    }

    /**
     * 相同"复习原文 + 修改建议"只生成一道复习题，多个错误类型可共用。
     */
    private void recordCorrectionReviewQuestions(
            User user,
            UserAnswer userAnswer,
            List<SavedCorrectionError> savedErrors,
            LocalDateTime now
    ) {
        Map<String, Long> questionIdsByContent = new LinkedHashMap<>();
        Map<Long, List<Long>> questionIdsByUserErrorType = new LinkedHashMap<>();
        for (SavedCorrectionError savedError : savedErrors) {
            UserAnswerErrorVO error = savedError.error();
            String key = savedError.reviewSourceText() + "\u0000" + error.suggestion();
            Long questionId = questionIdsByContent.computeIfAbsent(
                    key,
                    ignored -> createCorrectionReviewQuestion(
                            savedError.reviewSourceText(),
                            error.suggestion(),
                            userAnswer.getLearningMode(),
                            user.getId(),
                            error.userErrorTypeId(),
                            now
                    )
            );
            questionIdsByUserErrorType
                    .computeIfAbsent(error.userErrorTypeId(), ignored -> new ArrayList<>())
                    .add(questionId);
        }
        recordPracticeErrors(user, userAnswer, questionIdsByUserErrorType, now);
    }

    private Long createCorrectionReviewQuestion(
            String sourceText,
            String referenceText,
            String learningMode,
            Long userId,
            Long userErrorTypeId,
            LocalDateTime now
    ) {
        UserErrorType userErrorType = requireActiveUserErrorType(userErrorTypeId, userId);
        TranslationDirection direction = TranslationDirection.fromLearningMode(learningMode);
        Question question = new Question();
        question.setQuestionType(direction.shortQuestionType());
        question.setSourceText(sourceText);
        question.setContextText(direction == TranslationDirection.EN_TO_JA
                ? "Review of an expression corrected from Japanese writing"
                : "日语纠错错句复习");
        question.setLevel(DEFAULT_CORRECTION_REVIEW_LEVEL);
        question.setDifficulty(DEFAULT_CORRECTION_REVIEW_DIFFICULTY);
        question.setGrammarPoint(userErrorType.getName());
        question.setSpoken(false);
        question.setBusiness(false);
        question.setExam(false);
        return reviewQuestionWriter.save(question, referenceText, null, now);
    }

    /**
     * 文章题的修改建议即日文参考句，借此定位错误所在段落，同一句子只拆出一道复习题。
     */
    private void recordArticleReviewQuestions(
            User user,
            UserAnswer userAnswer,
            Question articleQuestion,
            List<UserAnswerErrorVO> savedErrors,
            LocalDateTime now
    ) {
        List<QuestionAnswer> answers = questionAnswerMapper.selectActiveAnswersByQuestionId(articleQuestion.getId());
        if (answers.size() != 1) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "文章题标准答案不合法");
        }
        List<String> sourceSegments = splitParagraphs(articleQuestion.getSourceText());
        List<String> referenceSegments = splitParagraphs(answers.getFirst().getAnswerText());
        if (sourceSegments.size() != referenceSegments.size()) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "文章题中日段落数不一致");
        }

        Map<String, Long> extractedQuestionIds = new LinkedHashMap<>();
        Map<Long, List<Long>> questionIdsByUserErrorType = new LinkedHashMap<>();
        for (UserAnswerErrorVO error : savedErrors) {
            String referenceText = error.suggestion().trim();
            int segmentIndex = referenceSegments.indexOf(referenceText);
            Long extractedQuestionId = extractedQuestionIds.computeIfAbsent(
                    referenceText,
                    ignored -> createArticleSentenceQuestion(
                            articleQuestion,
                            sourceSegments.get(segmentIndex),
                            referenceText,
                            user.getId(),
                            error.userErrorTypeId(),
                            now
                    )
            );
            questionIdsByUserErrorType
                    .computeIfAbsent(error.userErrorTypeId(), ignored -> new ArrayList<>())
                    .add(extractedQuestionId);
        }
        recordPracticeErrors(user, userAnswer, questionIdsByUserErrorType, now);
    }

    private Long createArticleSentenceQuestion(
            Question articleQuestion,
            String sourceText,
            String referenceText,
            Long userId,
            Long userErrorTypeId,
            LocalDateTime now
    ) {
        UserErrorType userErrorType = requireActiveUserErrorType(userErrorTypeId, userId);
        Question question = new Question();
        question.setQuestionType(
                TranslationDirection.fromQuestionType(articleQuestion.getQuestionType()).shortQuestionType());
        question.setSourceText(sourceText);
        question.setContextText(articleQuestion.getContextText() + "（文章错句复习）");
        question.setLevel(articleQuestion.getLevel());
        question.setDifficulty(articleQuestion.getDifficulty());
        question.setGrammarPoint(userErrorType.getName());
        question.setSpoken(articleQuestion.getSpoken());
        question.setBusiness(articleQuestion.getBusiness());
        question.setExam(articleQuestion.getExam());
        return reviewQuestionWriter.save(question, referenceText, null, now);
    }

    private void recordPracticeErrors(
            User user,
            UserAnswer userAnswer,
            Map<Long, List<Long>> questionIdsByUserErrorType,
            LocalDateTime now
    ) {
        questionIdsByUserErrorType.forEach((userErrorTypeId, questionIds) ->
                reviewService.recordPracticeErrors(
                        user.getId(), userAnswer.getId(), questionIds, userErrorTypeId, now));
    }

    private ResolvedUserErrorType resolveUserErrorType(
            Long userId,
            String learningMode,
            UserAnswerErrorConfirmItemRequest request,
            LocalDateTime now
    ) {
        if (CONFIRM_MODE_EXISTING.equals(request.mode())) {
            if (request.userErrorTypeId() == null) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "追加已有用户错误类型时 userErrorTypeId 不能为空");
            }
            UserErrorType userErrorType = requireActiveUserErrorType(request.userErrorTypeId(), userId);
            return new ResolvedUserErrorType(userErrorType.getErrorTypeId(), userErrorType.getId());
        }

        if (!CONFIRM_MODE_NEW.equals(request.mode())) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "不支持的错误确认方式");
        }
        if (request.errorTypeId() == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "新建用户错误类型时 errorTypeId 不能为空");
        }
        String name = requireText(request.userErrorTypeName(), "新建用户错误类型时 userErrorTypeName 不能为空");
        String description = requireText(
                request.userErrorTypeDescription(),
                "新建用户错误类型时 userErrorTypeDescription 不能为空"
        );
        UserErrorType existing = userErrorTypeMapper.selectActiveByUserIdAndErrorTypeIdAndName(
                userId,
                request.errorTypeId(),
                learningMode,
                name
        );
        if (existing != null) {
            if (!USER_ERROR_TYPE_STATUS_ACTIVE.equals(existing.getStatus())) {
                throw new BusinessException(ErrorCode.BUSINESS_ERROR, "同名用户错误类型已归档，请选择已有类型");
            }
            return new ResolvedUserErrorType(existing.getErrorTypeId(), existing.getId());
        }

        UserErrorType userErrorType = new UserErrorType();
        userErrorType.setUserId(userId);
        userErrorType.setErrorTypeId(request.errorTypeId());
        userErrorType.setLearningMode(learningMode);
        userErrorType.setName(name);
        userErrorType.setDescription(description);
        userErrorType.setStatus(USER_ERROR_TYPE_STATUS_ACTIVE);
        userErrorType.setCreatedAt(now);
        userErrorType.setUpdatedAt(now);
        userErrorTypeMapper.insertUserErrorType(userErrorType);
        return new ResolvedUserErrorType(userErrorType.getErrorTypeId(), userErrorType.getId());
    }

    private UserErrorType requireActiveUserErrorType(Long userErrorTypeId, Long userId) {
        UserErrorType userErrorType = userErrorTypeMapper.selectActiveByIdAndUserId(userErrorTypeId, userId);
        if (userErrorType == null) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "用户错误类型不存在或已归档");
        }
        if (userErrorType.getFocusType() == ReviewFocusType.EXPRESSION) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "表达卡片不能追加错误记录");
        }
        return userErrorType;
    }

    private String requireText(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, message);
        }
        return value.trim();
    }

    private UserAnswerErrorVO toUserAnswerErrorVO(UserAnswerError error) {
        return new UserAnswerErrorVO(
                error.getId(),
                error.getUserAnswerId(),
                error.getErrorTypeId(),
                error.getUserErrorTypeId(),
                error.getOriginalText(),
                error.getIssue(),
                error.getSuggestion(),
                error.getSeverity(),
                error.getSortOrder(),
                error.getCreatedAt()
        );
    }

    private record ResolvedUserErrorType(Long errorTypeId, Long userErrorTypeId) {
    }

    private record SavedCorrectionError(UserAnswerErrorVO error, String reviewSourceText) {
    }
}
