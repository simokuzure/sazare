package com.sazare.service.question;

import com.sazare.common.TranslationDirection;
import com.sazare.dto.AiArticleGenerationRequest;
import com.sazare.dto.AiArticleRetryContext;
import com.sazare.dto.AiQuestionGenerationRequest;
import com.sazare.dto.AiQuestionTagOptionDTO;
import com.sazare.dto.QuestionEmbeddingMatch;
import com.sazare.entity.Tag;
import com.sazare.exception.BusinessException;
import com.sazare.exception.ErrorCode;
import com.sazare.service.ai.AiQuestionClient;
import com.sazare.service.ai.AiQuestionPrompt;
import com.sazare.service.ai.prompt.AiArticleQuestionPromptBuilder;
import com.sazare.service.ai.prompt.AiQuestionPromptBuilder;
import com.sazare.service.ai.validation.AiQuestionGenerationResponseValidator;
import com.sazare.service.ai.validation.AiQuestionGenerationResponseValidator.ValidatedArticle;
import com.sazare.service.ai.validation.AiQuestionGenerationResponseValidator.ValidatedQuestion;
import com.sazare.vo.QuestionVO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static com.sazare.util.AiPromptOptionUtils.toTagOptions;
import static com.sazare.util.QuestionVOConverter.toQuestionVO;

/**
 * AI 出题：调用模型生成短句题 / 文章题，并基于向量相似度去重后入库。
 */
@Service
public class QuestionGenerationService {

    private static final String TAG_TYPE_SCENE = "SCENE";
    private static final String TAG_TYPE_FUNCTION = "FUNCTION";
    private static final int MAX_GENERATION_ATTEMPTS = 3;

    private final QuestionTagService questionTagService;
    private final AiQuestionPromptBuilder promptBuilder;
    private final AiQuestionClient aiQuestionClient;
    private final AiQuestionGenerationResponseValidator generationResponseValidator;
    private final QuestionEmbeddingService questionEmbeddingService;
    private final GeneratedQuestionPersistenceService generatedQuestionPersistenceService;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;

    public QuestionGenerationService(
            QuestionTagService questionTagService,
            AiQuestionPromptBuilder promptBuilder,
            AiQuestionClient aiQuestionClient,
            AiQuestionGenerationResponseValidator generationResponseValidator,
            QuestionEmbeddingService questionEmbeddingService,
            GeneratedQuestionPersistenceService generatedQuestionPersistenceService,
            TransactionTemplate transactionTemplate,
            ObjectMapper objectMapper
    ) {
        this.questionTagService = questionTagService;
        this.promptBuilder = promptBuilder;
        this.aiQuestionClient = aiQuestionClient;
        this.generationResponseValidator = generationResponseValidator;
        this.questionEmbeddingService = questionEmbeddingService;
        this.generatedQuestionPersistenceService = generatedQuestionPersistenceService;
        this.transactionTemplate = transactionTemplate;
        this.objectMapper = objectMapper;
    }

    public List<QuestionVO> generateQuestions(AiQuestionGenerationRequest request) {
        TranslationDirection direction = TranslationDirection.fromLearningMode(request.learningMode());
        List<Tag> sceneTags = questionTagService.loadCandidateTags(TAG_TYPE_SCENE, request.sceneTagCodes());
        List<Tag> functionTags = questionTagService.loadCandidateTags(TAG_TYPE_FUNCTION, request.functionTagCodes());
        if (sceneTags.isEmpty()) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "没有可用场景标签");
        }

        List<AiQuestionTagOptionDTO> sceneTagOptions = toTagOptions(sceneTags, direction);
        List<AiQuestionTagOptionDTO> functionTagOptions = toTagOptions(functionTags, direction);
        List<String> promptExcludedSourceTexts = new ArrayList<>(emptyIfNull(request.excludedSourceTexts()));
        List<PreparedGeneratedQuestion> acceptedQuestions = new ArrayList<>();

        for (int attempt = 0;
             attempt < MAX_GENERATION_ATTEMPTS && acceptedQuestions.size() < request.questionCount();
             attempt++) {
            AiQuestionGenerationRequest attemptRequest = createRetryRequest(
                    request,
                    request.questionCount() - acceptedQuestions.size(),
                    promptExcludedSourceTexts
            );
            AiQuestionPrompt prompt = promptBuilder.build(attemptRequest, sceneTagOptions, functionTagOptions);
            List<ValidatedQuestion> validatedQuestions = generationResponseValidator.validateQuestions(
                    attemptRequest,
                    aiQuestionClient.generateQuestions(prompt, attemptRequest, sceneTagOptions, functionTagOptions),
                    questionTagService.toTagMap(sceneTags),
                    questionTagService.toTagMap(functionTags)
            );

            for (ValidatedQuestion validatedQuestion : validatedQuestions) {
                String sourceText = validatedQuestion.question().sourceText();
                List<Float> embedding = questionEmbeddingService.embedQuestion(sourceText);
                if (!isDuplicate(embedding, acceptedQuestions, validatedQuestion.question().questionType())) {
                    acceptedQuestions.add(new PreparedGeneratedQuestion(validatedQuestion, embedding));
                }
                promptExcludedSourceTexts.add(sourceText.trim());
            }
        }

        if (acceptedQuestions.size() != request.questionCount()) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "AI 生成题目存在近似重复，补生成后仍未达到要求数量");
        }
        return transactionTemplate.execute(status -> acceptedQuestions.stream().map(this::saveQuestion).toList());
    }

    public QuestionVO generateArticle(AiArticleGenerationRequest request) {
        TranslationDirection direction = TranslationDirection.fromLearningMode(request.learningMode());
        Tag genreTag = questionTagService.resolveArticleGenre(request.genreTagCode());
        AiArticleGenerationRequest effectiveRequest = request.genreTagCode() == null
                ? new AiArticleGenerationRequest(
                        request.level(),
                        request.difficulty(),
                        genreTag.getCode(),
                        request.topic(),
                        request.extraRequirements(),
                        request.learningMode(),
                        request.lengthTier()
                )
                : request;
        AiQuestionTagOptionDTO genreOption = new AiQuestionTagOptionDTO(
                genreTag.getCode(),
                direction == TranslationDirection.EN_TO_JA ? genreTag.getNameEn() : genreTag.getName(),
                direction == TranslationDirection.EN_TO_JA ? genreTag.getDescriptionEn() : genreTag.getDescription()
        );
        AiArticleQuestionPromptBuilder articlePromptBuilder = new AiArticleQuestionPromptBuilder(objectMapper);
        AiArticleRetryContext retryContext = null;

        for (int attempt = 0; attempt < MAX_GENERATION_ATTEMPTS; attempt++) {
            String seed = UUID.randomUUID().toString();
            AiQuestionPrompt prompt = articlePromptBuilder.build(effectiveRequest, genreOption, seed, retryContext);
            ValidatedArticle article = generationResponseValidator.validateArticle(
                    effectiveRequest,
                    aiQuestionClient.generateArticle(prompt, effectiveRequest, seed),
                    seed
            );
            List<Float> embedding = questionEmbeddingService.embedArticleBody(article.sourceText());
            List<QuestionEmbeddingMatch> matches = questionEmbeddingService.findSimilarQuestions(
                    embedding,
                    direction.articleQuestionType()
            );
            if (!matches.isEmpty()) {
                retryContext = createArticleRetryContext(article.sourceText(), matches);
                continue;
            }
            return transactionTemplate.execute(status -> {
                var saved = generatedQuestionPersistenceService.saveArticle(article, genreTag, embedding);
                return toQuestionVO(saved.question(), saved.tags(), saved.answers());
            });
        }
        throw new BusinessException(ErrorCode.BUSINESS_ERROR, "AI 生成文章存在近似重复，补生成后仍未获得可用文章");
    }

    private AiQuestionGenerationRequest createRetryRequest(
            AiQuestionGenerationRequest request,
            int questionCount,
            List<String> excludedSourceTexts
    ) {
        return new AiQuestionGenerationRequest(
                questionCount,
                request.level(),
                request.difficulty(),
                request.sceneTagCodes(),
                request.functionTagCodes(),
                List.copyOf(excludedSourceTexts),
                request.extraRequirements(),
                request.learningMode()
        );
    }

    /**
     * 中译日短句题跨题型去重，其它题型只在同题型内去重；同一批次内已接受的题目也参与比较。
     */
    private boolean isDuplicate(
            List<Float> embedding,
            List<PreparedGeneratedQuestion> acceptedQuestions,
            String questionType
    ) {
        List<QuestionEmbeddingMatch> matches = TranslationDirection.ZH_TO_JA.shortQuestionType().equals(questionType)
                ? questionEmbeddingService.findSimilarQuestions(embedding)
                : questionEmbeddingService.findSimilarQuestions(embedding, questionType);
        if (!matches.isEmpty()) {
            return true;
        }
        return acceptedQuestions.stream()
                .anyMatch(accepted -> questionEmbeddingService.isSimilar(embedding, accepted.embedding()));
    }

    private AiArticleRetryContext createArticleRetryContext(
            String rejectedArticle,
            List<QuestionEmbeddingMatch> matches
    ) {
        double highestSimilarity = matches.getFirst().similarity();
        String rejectionReason = String.format(
                Locale.ROOT,
                "正文向量与 %d 篇历史文章相似，最高相似度为 %.4f，达到拒绝阈值 %.2f。",
                matches.size(),
                highestSimilarity,
                QuestionEmbeddingService.SIMILARITY_THRESHOLD
        );
        return new AiArticleRetryContext(rejectionReason, rejectedArticle, List.copyOf(matches));
    }

    private QuestionVO saveQuestion(PreparedGeneratedQuestion preparedQuestion) {
        var saved = generatedQuestionPersistenceService.saveShort(
                preparedQuestion.question(),
                preparedQuestion.embedding()
        );
        return toQuestionVO(saved.question(), saved.tags(), saved.answers());
    }

    private List<String> emptyIfNull(List<String> values) {
        return values == null ? List.of() : values;
    }

    private record PreparedGeneratedQuestion(
            ValidatedQuestion question,
            List<Float> embedding
    ) {
    }
}
