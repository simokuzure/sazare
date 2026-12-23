package com.sazare.service.question;

import com.sazare.common.TranslationDirection;
import com.sazare.dto.AiAnswerErrorAnalysisDTO;
import com.sazare.dto.AiAnswerRecommendedExpressionDTO;
import com.sazare.dto.AiAnswerReviewCommentsDTO;
import com.sazare.dto.AiAnswerReviewDTO;
import com.sazare.dto.AiAnswerScoringRequest;
import com.sazare.dto.AiArticleSentenceReviewDTO;
import com.sazare.dto.AiErrorTypeOptionDTO;
import com.sazare.dto.AiExpressionVariantsDTO;
import com.sazare.dto.AiQuestionTagOptionDTO;
import com.sazare.entity.Question;
import com.sazare.entity.QuestionAnswer;
import com.sazare.entity.User;
import com.sazare.entity.UserAnswer;
import com.sazare.exception.BusinessException;
import com.sazare.exception.ErrorCode;
import com.sazare.mapper.QuestionAnswerMapper;
import com.sazare.mapper.QuestionMapper;
import com.sazare.mapper.TagMapper;
import com.sazare.mapper.UserAnswerMapper;
import com.sazare.mapper.UserMapper;
import com.sazare.service.DictionaryCacheService;
import com.sazare.service.ai.AiAnswerScoringClient;
import com.sazare.service.ai.AiQuestionPrompt;
import com.sazare.service.ai.prompt.AiAnswerScoringPromptBuilder;
import com.sazare.service.ai.validation.AiAnswerScoringResponseValidator;
import com.sazare.vo.AnswerErrorAnalysisVO;
import com.sazare.vo.AnswerRecommendedExpressionVO;
import com.sazare.vo.AnswerReviewCommentsVO;
import com.sazare.vo.AnswerReviewVO;
import com.sazare.vo.AnswerScoresVO;
import com.sazare.vo.ArticleSentenceReviewVO;
import com.sazare.vo.ExpressionVariantsVO;
import com.sazare.vo.ExpressionVariantsVO.AlternativeVO;
import com.sazare.vo.ExpressionVariantsVO.PolitenessVariantVO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static com.sazare.util.AiPromptOptionUtils.localizeErrorTypes;
import static com.sazare.util.AiPromptOptionUtils.toTagOptions;
import static com.sazare.util.LanguageTextUtils.containsJapaneseKana;
import static com.sazare.util.LanguageTextUtils.normalizeText;

/**
 * 练习作答的 AI 评分：校验作答、调用模型评分，并在事务内保存评分结果。
 */
@Service
public class QuestionAnswerScoringService {

    private static final String LOCAL_DEFAULT_USER_CODE = "LOCAL_DEFAULT";
    private static final String ANSWER_STATUS_SUBMITTED = "SUBMITTED";
    private static final String ANSWER_STATUS_REVIEWED = "REVIEWED";
    private static final String ARTICLE_SEPARATOR = "\n\n";
    private static final int SHORT_ANSWER_MAX_LENGTH = 2000;
    private static final int ARTICLE_ANSWER_MAX_LENGTH = 5000;

    private final QuestionMapper questionMapper;
    private final QuestionAnswerMapper questionAnswerMapper;
    private final TagMapper tagMapper;
    private final UserMapper userMapper;
    private final UserAnswerMapper userAnswerMapper;
    private final DictionaryCacheService dictionaryCacheService;
    private final AiAnswerScoringPromptBuilder answerScoringPromptBuilder;
    private final AiAnswerScoringClient aiAnswerScoringClient;
    private final AiAnswerScoringResponseValidator answerScoringResponseValidator;
    private final TransactionTemplate transactionTemplate;

    public QuestionAnswerScoringService(
            QuestionMapper questionMapper,
            QuestionAnswerMapper questionAnswerMapper,
            TagMapper tagMapper,
            UserMapper userMapper,
            UserAnswerMapper userAnswerMapper,
            DictionaryCacheService dictionaryCacheService,
            AiAnswerScoringPromptBuilder answerScoringPromptBuilder,
            AiAnswerScoringClient aiAnswerScoringClient,
            AiAnswerScoringResponseValidator answerScoringResponseValidator,
            TransactionTemplate transactionTemplate
    ) {
        this.questionMapper = questionMapper;
        this.questionAnswerMapper = questionAnswerMapper;
        this.tagMapper = tagMapper;
        this.userMapper = userMapper;
        this.userAnswerMapper = userAnswerMapper;
        this.dictionaryCacheService = dictionaryCacheService;
        this.answerScoringPromptBuilder = answerScoringPromptBuilder;
        this.aiAnswerScoringClient = aiAnswerScoringClient;
        this.answerScoringResponseValidator = answerScoringResponseValidator;
        this.transactionTemplate = transactionTemplate;
    }

    public AnswerReviewVO submitAnswer(Long questionId, AiAnswerScoringRequest request) {
        Question question = questionMapper.selectActiveQuestionById(questionId);
        if (question == null) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "题目不存在或不可用");
        }
        List<QuestionAnswer> standardAnswers = questionAnswerMapper.selectActiveAnswersByQuestionId(questionId);
        if (standardAnswers.isEmpty()) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "题目没有可用标准答案");
        }

        User user = userMapper.selectEnabledUserByCode(LOCAL_DEFAULT_USER_CODE);
        if (user == null) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "本地用户不存在或不可用");
        }

        TranslationDirection direction = TranslationDirection.fromQuestionType(question.getQuestionType());
        List<AiQuestionTagOptionDTO> tagOptions = toTagOptions(
                tagMapper.selectEnabledTagsByQuestionId(questionId), direction);
        List<AiErrorTypeOptionDTO> errorTypeOptions = localizeErrorTypes(
                dictionaryCacheService.getEnabledLeafErrorTypes(), direction);
        if (errorTypeOptions.isEmpty()) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "没有可用的二级错误类型");
        }
        Map<String, AiErrorTypeOptionDTO> errorTypesByCode = errorTypeOptions.stream()
                .collect(Collectors.toMap(AiErrorTypeOptionDTO::code, option -> option));
        String answerText = normalizeText(request.answerText());
        validateAnswerText(question, direction, answerText);

        AiAnswerScoringRequest normalizedRequest = new AiAnswerScoringRequest(answerText);
        AiQuestionPrompt prompt = answerScoringPromptBuilder.build(
                question,
                standardAnswers,
                tagOptions,
                errorTypeOptions,
                normalizedRequest
        );
        AiAnswerReviewDTO review = answerScoringResponseValidator.validate(
                aiAnswerScoringClient.scoreAnswer(prompt, normalizedRequest, question, standardAnswers, tagOptions),
                errorTypesByCode,
                answerText,
                question,
                standardAnswers
        );
        return transactionTemplate.execute(status -> saveReviewedAnswer(
                user.getId(), questionId, answerText, direction.learningMode(), review, errorTypesByCode,
                toExpressionVariantsVO(review, standardAnswers)));
    }

    private void validateAnswerText(Question question, TranslationDirection direction, String answerText) {
        boolean article = direction.isArticle(question.getQuestionType());
        int maxAnswerLength = article ? ARTICLE_ANSWER_MAX_LENGTH : SHORT_ANSWER_MAX_LENGTH;
        if (answerText.length() > maxAnswerLength) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "答案长度不能超过 " + maxAnswerLength + " 个字符");
        }
        if (article && !containsJapaneseKana(answerText)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "文章答案必须包含日语假名");
        }
    }

    private AnswerReviewVO saveReviewedAnswer(
            Long userId,
            Long questionId,
            String answerText,
            String learningMode,
            AiAnswerReviewDTO review,
            Map<String, AiErrorTypeOptionDTO> errorTypesByCode,
            ExpressionVariantsVO expressionVariants
    ) {
        UserAnswer userAnswer = saveSubmittedAnswer(userId, questionId, answerText, learningMode);
        LocalDateTime updatedAt = LocalDateTime.now();
        userAnswerMapper.updateReviewed(
                userAnswer.getId(),
                review.scores().grammarVocabularyScore(),
                review.scores().naturalFluencyScore(),
                review.scores().scenarioAdaptationScore(),
                review.scores().informationCompletenessScore(),
                review.totalScore(),
                review.overallComment().trim(),
                updatedAt
        );
        userAnswer.setAnswerStatus(ANSWER_STATUS_REVIEWED);
        userAnswer.setGrammarVocabularyScore(review.scores().grammarVocabularyScore());
        userAnswer.setNaturalFluencyScore(review.scores().naturalFluencyScore());
        userAnswer.setScenarioAdaptationScore(review.scores().scenarioAdaptationScore());
        userAnswer.setInformationCompletenessScore(review.scores().informationCompletenessScore());
        userAnswer.setTotalScore(review.totalScore());
        userAnswer.setAiOverallComment(review.overallComment().trim());
        userAnswer.setUpdatedAt(updatedAt);
        return toAnswerReviewVO(userAnswer, review, errorTypesByCode, expressionVariants);
    }

    private UserAnswer saveSubmittedAnswer(Long userId, Long questionId, String answerText, String learningMode) {
        LocalDateTime now = LocalDateTime.now();
        UserAnswer userAnswer = new UserAnswer();
        userAnswer.setUserId(userId);
        userAnswer.setQuestionId(questionId);
        userAnswer.setLearningMode(learningMode);
        userAnswer.setAnswerText(answerText);
        userAnswer.setAnswerStatus(ANSWER_STATUS_SUBMITTED);
        userAnswer.setDeleted(false);
        userAnswer.setCreatedAt(now);
        userAnswer.setUpdatedAt(now);
        userAnswerMapper.insertUserAnswer(userAnswer);
        return userAnswer;
    }

    private AnswerReviewVO toAnswerReviewVO(
            UserAnswer userAnswer,
            AiAnswerReviewDTO review,
            Map<String, AiErrorTypeOptionDTO> errorTypesByCode,
            ExpressionVariantsVO expressionVariants
    ) {
        return new AnswerReviewVO(
                userAnswer.getId(),
                userAnswer.getQuestionId(),
                userAnswer.getAnswerText(),
                userAnswer.getAnswerStatus(),
                toAnswerScoresVO(userAnswer),
                userAnswer.getTotalScore(),
                userAnswer.getAiOverallComment(),
                toAnswerReviewCommentsVO(review.comments()),
                review.sentenceReviews() == null
                        ? null
                        : review.sentenceReviews().stream()
                                .map(AiArticleSentenceReviewDTO::revisedText)
                                .collect(Collectors.joining(ARTICLE_SEPARATOR)),
                review.sentenceReviews() == null
                        ? List.of()
                        : review.sentenceReviews().stream()
                                .map(this::toArticleSentenceReviewVO)
                                .toList(),
                review.errorAnalysis().stream()
                        .map(error -> toAnswerErrorAnalysisVO(error, errorTypesByCode))
                        .toList(),
                review.revisionSuggestions().stream().map(String::trim).toList(),
                review.recommendedExpressions().stream().map(this::toAnswerRecommendedExpressionVO).toList(),
                expressionVariants,
                userAnswer.getCreatedAt(),
                userAnswer.getUpdatedAt()
        );
    }

    /**
     * 本题所在档不由 AI 重复生成，直接取第一条同语体说法，没有时退回标准答案。
     */
    private ExpressionVariantsVO toExpressionVariantsVO(
            AiAnswerReviewDTO review,
            List<QuestionAnswer> standardAnswers
    ) {
        AiExpressionVariantsDTO variants = review.expressionVariants();
        if (variants == null) {
            return null;
        }
        List<PolitenessVariantVO> politenessLevels = new ArrayList<>();
        if (!variants.politenessLevels().isEmpty()) {
            String currentExpression = variants.alternatives().isEmpty()
                    ? standardAnswers.getFirst().getAnswerText()
                    : variants.alternatives().getFirst().expression();
            politenessLevels.add(new PolitenessVariantVO(
                    variants.questionPoliteness(), currentExpression, variants.questionAudience(), null, true));
            variants.politenessLevels().forEach(item -> politenessLevels.add(new PolitenessVariantVO(
                    item.politeness(), item.expression(), item.audience(), item.contextText(), false)));
            politenessLevels.sort(Comparator.comparing(PolitenessVariantVO::politeness));
        }
        return new ExpressionVariantsVO(
                variants.answerNatural() && review.errorAnalysis().isEmpty(),
                variants.answerPoliteness(),
                variants.alternatives().stream()
                        .map(item -> new AlternativeVO(item.expression(), item.note()))
                        .toList(),
                List.copyOf(politenessLevels));
    }

    private ArticleSentenceReviewVO toArticleSentenceReviewVO(AiArticleSentenceReviewDTO review) {
        return new ArticleSentenceReviewVO(
                review.sourceSegmentIndex(),
                review.sourceText(),
                review.referenceText(),
                review.answerExcerpt(),
                review.revisedText(),
                review.comment().trim()
        );
    }

    private AnswerScoresVO toAnswerScoresVO(UserAnswer userAnswer) {
        return new AnswerScoresVO(
                userAnswer.getGrammarVocabularyScore(),
                userAnswer.getNaturalFluencyScore(),
                userAnswer.getScenarioAdaptationScore(),
                userAnswer.getInformationCompletenessScore()
        );
    }

    private AnswerReviewCommentsVO toAnswerReviewCommentsVO(AiAnswerReviewCommentsDTO comments) {
        return new AnswerReviewCommentsVO(
                comments.grammarComment().trim(),
                comments.vocabularyComment().trim(),
                comments.naturalnessComment().trim(),
                comments.scenarioComment().trim()
        );
    }

    private AnswerErrorAnalysisVO toAnswerErrorAnalysisVO(
            AiAnswerErrorAnalysisDTO error,
            Map<String, AiErrorTypeOptionDTO> errorTypesByCode
    ) {
        AiErrorTypeOptionDTO errorType = errorTypesByCode.get(error.errorTypeCode());
        return new AnswerErrorAnalysisVO(
                errorType.code(),
                errorType.id(),
                errorType.code(),
                errorType.name(),
                error.original().trim(),
                error.issue().trim(),
                error.suggestion().trim(),
                error.severity(),
                error.suggestedUserErrorTypeName().trim(),
                error.suggestedUserErrorTypeDescription().trim()
        );
    }

    private AnswerRecommendedExpressionVO toAnswerRecommendedExpressionVO(AiAnswerRecommendedExpressionDTO expression) {
        return new AnswerRecommendedExpressionVO(
                expression.expression().trim(),
                expression.usage().trim(),
                expression.formality(),
                expression.note().trim()
        );
    }
}
