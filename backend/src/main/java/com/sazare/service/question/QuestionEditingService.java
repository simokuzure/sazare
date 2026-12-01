package com.sazare.service.question;

import com.sazare.common.TranslationDirection;
import com.sazare.dto.AiQuestionAnswerDTO;
import com.sazare.dto.QuestionAnswerRequest;
import com.sazare.dto.QuestionCreateRequest;
import com.sazare.dto.QuestionUpdateRequest;
import com.sazare.entity.Question;
import com.sazare.entity.QuestionAnswer;
import com.sazare.entity.Tag;
import com.sazare.exception.BusinessException;
import com.sazare.exception.ErrorCode;
import com.sazare.mapper.QuestionAnswerMapper;
import com.sazare.mapper.QuestionMapper;
import com.sazare.mapper.QuestionTagMapper;
import com.sazare.vo.QuestionVO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static com.sazare.util.LanguageTextUtils.normalizeText;
import static com.sazare.util.QuestionVOConverter.toQuestionVO;

/**
 * 手工新增与编辑题目。向量计算放在事务外，避免远程调用占用数据库连接。
 */
@Service
public class QuestionEditingService {

    private static final String SOURCE_TYPE_MANUAL = "MANUAL";
    private static final String SOURCE_TYPE_REVIEW_DERIVED = "REVIEW_DERIVED";

    private final QuestionMapper questionMapper;
    private final QuestionAnswerMapper questionAnswerMapper;
    private final QuestionTagMapper questionTagMapper;
    private final QuestionTagService questionTagService;
    private final QuestionContentValidator contentValidator;
    private final QuestionEmbeddingService questionEmbeddingService;
    private final TransactionTemplate transactionTemplate;

    public QuestionEditingService(
            QuestionMapper questionMapper,
            QuestionAnswerMapper questionAnswerMapper,
            QuestionTagMapper questionTagMapper,
            QuestionTagService questionTagService,
            QuestionContentValidator contentValidator,
            QuestionEmbeddingService questionEmbeddingService,
            TransactionTemplate transactionTemplate
    ) {
        this.questionMapper = questionMapper;
        this.questionAnswerMapper = questionAnswerMapper;
        this.questionTagMapper = questionTagMapper;
        this.questionTagService = questionTagService;
        this.contentValidator = contentValidator;
        this.questionEmbeddingService = questionEmbeddingService;
        this.transactionTemplate = transactionTemplate;
    }

    public QuestionVO create(QuestionCreateRequest request) {
        contentValidator.validateSourceText(request.questionType(), request.sourceText());
        List<Tag> tags = questionTagService.loadQuestionTags(request.tagCodes());
        contentValidator.validateSelectedTags(request.questionType(), tags);
        List<AiQuestionAnswerDTO> answers = toAnswerDTOs(request.answers());
        contentValidator.validateAnswers(request.questionType(), request.sourceText(), answers);

        Question question = new Question();
        question.setQuestionType(request.questionType());
        question.setSourceText(request.sourceText().trim());
        question.setContextText(request.contextText().trim());
        question.setLevel(request.level().trim());
        question.setDifficulty(request.difficulty());
        question.setGrammarPoint(request.grammarPoint().trim());
        question.setSpoken(request.spoken());
        question.setBusiness(request.business());
        question.setExam(request.exam());
        question.setSourceType(SOURCE_TYPE_MANUAL);
        question.setEnabled(true);
        question.setDeleted(false);
        List<Float> embedding = embedQuestion(question);
        return transactionTemplate.execute(status -> {
            LocalDateTime persistedAt = LocalDateTime.now();
            question.setCreatedAt(persistedAt);
            question.setUpdatedAt(persistedAt);
            questionMapper.insertQuestion(question);
            questionEmbeddingService.saveEmbedding(question, embedding);
            List<QuestionAnswer> savedAnswers = saveAnswers(question.getId(), answers, persistedAt);
            saveQuestionTags(question.getId(), tags);
            return toQuestionVO(question, tags, savedAnswers);
        });
    }

    public QuestionVO update(Question existingQuestion, QuestionUpdateRequest request) {
        String questionType = existingQuestion.getQuestionType();
        contentValidator.validateSourceText(questionType, request.sourceText());
        List<Tag> tags = questionTagService.loadQuestionTags(request.tagCodes());
        contentValidator.validateSelectedTags(questionType, tags);
        List<AiQuestionAnswerDTO> answers = toAnswerDTOs(request.answers());
        contentValidator.validateAnswers(questionType, request.sourceText(), answers);

        Question question = new Question();
        question.setId(existingQuestion.getId());
        question.setQuestionType(questionType);
        question.setSourceText(normalizeText(request.sourceText()));
        question.setContextText(request.contextText().trim());
        question.setLevel(request.level().trim());
        question.setDifficulty(request.difficulty());
        question.setGrammarPoint(request.grammarPoint().trim());
        question.setSpoken(request.spoken());
        question.setBusiness(request.business());
        question.setExam(request.exam());
        question.setSourceType(existingQuestion.getSourceType());
        question.setEnabled(existingQuestion.getEnabled());
        question.setDeleted(false);
        question.setCreatedAt(existingQuestion.getCreatedAt());
        List<Float> embedding = requiresEmbeddingUpdate(existingQuestion, question)
                ? embedQuestion(question)
                : null;
        return transactionTemplate.execute(status -> saveUpdatedQuestion(question, tags, answers, embedding));
    }

    private QuestionVO saveUpdatedQuestion(
            Question question,
            List<Tag> tags,
            List<AiQuestionAnswerDTO> answers,
            List<Float> embedding
    ) {
        question.setUpdatedAt(LocalDateTime.now());
        if (questionMapper.updateQuestion(question) == 0) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "题目不存在或已删除");
        }
        if (embedding != null) {
            questionEmbeddingService.saveEmbedding(question, embedding);
        }

        questionAnswerMapper.logicalDeleteByQuestionId(question.getId());
        questionTagMapper.deleteQuestionTagsByQuestionId(question.getId());
        List<QuestionAnswer> savedAnswers = saveAnswers(question.getId(), answers, question.getUpdatedAt());
        saveQuestionTags(question.getId(), tags);
        return toQuestionVO(question, tags, savedAnswers);
    }

    private List<Float> embedQuestion(Question question) {
        TranslationDirection direction = TranslationDirection.fromQuestionType(question.getQuestionType());
        return direction.isArticle(question.getQuestionType())
                ? questionEmbeddingService.embedArticleBody(question.getSourceText())
                : questionEmbeddingService.embedQuestion(question.getSourceText());
    }

    /**
     * 复习衍生题不参与向量去重，因此编辑时也无需重算向量。
     */
    private boolean requiresEmbeddingUpdate(Question existingQuestion, Question updatedQuestion) {
        if (SOURCE_TYPE_REVIEW_DERIVED.equals(updatedQuestion.getSourceType())) {
            return false;
        }
        String existingHash = questionEmbeddingService.contentHash(
                existingQuestion.getQuestionType(),
                existingQuestion.getSourceText()
        );
        String updatedHash = questionEmbeddingService.contentHash(
                updatedQuestion.getQuestionType(),
                updatedQuestion.getSourceText()
        );
        return !Objects.equals(existingHash, updatedHash);
    }

    private List<AiQuestionAnswerDTO> toAnswerDTOs(List<QuestionAnswerRequest> requests) {
        return requests.stream()
                .map(request -> new AiQuestionAnswerDTO(
                        request.answerText(),
                        request.answerType(),
                        request.primaryAnswer(),
                        request.sortOrder()
                ))
                .toList();
    }

    private List<QuestionAnswer> saveAnswers(Long questionId, List<AiQuestionAnswerDTO> answerDTOs, LocalDateTime now) {
        List<QuestionAnswer> answers = new ArrayList<>();
        for (AiQuestionAnswerDTO answerDTO : answerDTOs) {
            QuestionAnswer answer = new QuestionAnswer();
            answer.setQuestionId(questionId);
            answer.setAnswerText(answerDTO.answerText().trim());
            answer.setAnswerType(answerDTO.answerType());
            answer.setPrimaryAnswer(answerDTO.primaryAnswer());
            answer.setSortOrder(answerDTO.sortOrder());
            answer.setDeleted(false);
            answer.setCreatedAt(now);
            answer.setUpdatedAt(now);
            questionAnswerMapper.insertQuestionAnswer(answer);
            answers.add(answer);
        }
        return answers;
    }

    private void saveQuestionTags(Long questionId, List<Tag> tags) {
        for (Tag tag : tags) {
            questionTagMapper.insertQuestionTag(questionId, tag.getId());
        }
    }
}
