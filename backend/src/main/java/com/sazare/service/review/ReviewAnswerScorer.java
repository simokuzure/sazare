package com.sazare.service.review;

import com.sazare.common.ReviewFocusType;
import com.sazare.common.TranslationDirection;
import com.sazare.dto.AiErrorTypeOptionDTO;
import com.sazare.dto.AiReviewDTO;
import com.sazare.entity.ErrorType;
import com.sazare.entity.Question;
import com.sazare.entity.QuestionAnswer;
import com.sazare.entity.UserErrorType;
import com.sazare.exception.BusinessException;
import com.sazare.exception.ErrorCode;
import com.sazare.service.DictionaryCacheService;
import com.sazare.service.ai.AiQuestionPrompt;
import com.sazare.service.ai.AiReviewScoringClient;
import com.sazare.service.ai.prompt.AiReviewScoringPromptBuilder;
import com.sazare.service.ai.validation.ReviewAiResponseValidator;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.sazare.util.AiPromptOptionUtils.localizeErrorTypes;

/**
 * 调用 AI 对复习作答评分，并对返回结果做结构校验。
 */
@Component
public class ReviewAnswerScorer {

    private final DictionaryCacheService dictionaryCacheService;
    private final AiReviewScoringPromptBuilder scoringPromptBuilder;
    private final AiReviewScoringClient scoringClient;
    private final ReviewAiResponseValidator aiResponseValidator;

    public ReviewAnswerScorer(
            DictionaryCacheService dictionaryCacheService,
            AiReviewScoringPromptBuilder scoringPromptBuilder,
            AiReviewScoringClient scoringClient,
            ReviewAiResponseValidator aiResponseValidator
    ) {
        this.dictionaryCacheService = dictionaryCacheService;
        this.scoringPromptBuilder = scoringPromptBuilder;
        this.scoringClient = scoringClient;
        this.aiResponseValidator = aiResponseValidator;
    }

    /**
     * @param errorType        系统错误类型；表达卡片为 null
     * @param targetExpression 表达卡片的目标说法；错误卡片为 null
     */
    public ScoredReview score(
            UserErrorType userErrorType,
            ErrorType errorType,
            String targetExpression,
            Question question,
            List<QuestionAnswer> standardAnswers,
            String answerText
    ) {
        TranslationDirection direction = TranslationDirection.fromLearningMode(userErrorType.getLearningMode());
        List<AiErrorTypeOptionDTO> errorTypeOptions = localizeErrorTypes(
                dictionaryCacheService.getEnabledLeafErrorTypes(), direction);
        Map<String, AiErrorTypeOptionDTO> errorTypesByCode = errorTypeOptions.stream()
                .collect(Collectors.toMap(AiErrorTypeOptionDTO::code, Function.identity()));
        try {
            AiQuestionPrompt prompt = userErrorType.getFocusType() == ReviewFocusType.EXPRESSION
                    ? scoringPromptBuilder.buildForExpression(
                            userErrorType, targetExpression, question, standardAnswers, errorTypeOptions, answerText)
                    : scoringPromptBuilder.build(
                            userErrorType, errorType, question, standardAnswers, errorTypeOptions, answerText);
            AiReviewDTO review = aiResponseValidator.parseScoring(
                    scoringClient.scoreAnswer(prompt), errorTypesByCode, answerText.trim());
            return new ScoredReview(review, errorTypesByCode);
        } catch (BusinessException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "复习 AI 评分失败");
        }
    }

    public record ScoredReview(AiReviewDTO review, Map<String, AiErrorTypeOptionDTO> errorTypesByCode) {
    }
}
