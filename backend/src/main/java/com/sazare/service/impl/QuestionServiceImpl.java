package com.sazare.service.impl;

import com.sazare.common.TranslationDirection;
import com.sazare.dto.AiAnswerScoringRequest;
import com.sazare.dto.AiArticleGenerationRequest;
import com.sazare.dto.AiQuestionGenerationRequest;
import com.sazare.dto.QuestionCreateRequest;
import com.sazare.dto.QuestionEmbeddingBackfillRequest;
import com.sazare.dto.QuestionEnabledRequest;
import com.sazare.dto.QuestionQueryRequest;
import com.sazare.dto.QuestionTagRow;
import com.sazare.dto.QuestionUpdateRequest;
import com.sazare.entity.Question;
import com.sazare.entity.QuestionAnswer;
import com.sazare.exception.BusinessException;
import com.sazare.exception.ErrorCode;
import com.sazare.mapper.QuestionAnswerMapper;
import com.sazare.mapper.QuestionMapper;
import com.sazare.mapper.ReviewCycleQuestionMapper;
import com.sazare.mapper.TagMapper;
import com.sazare.service.QuestionService;
import com.sazare.service.question.QuestionAnswerScoringService;
import com.sazare.service.question.QuestionEditingService;
import com.sazare.service.question.QuestionEmbeddingService;
import com.sazare.service.question.QuestionGenerationService;
import com.sazare.vo.AnswerReviewVO;
import com.sazare.vo.PageVO;
import com.sazare.vo.QuestionEmbeddingBackfillVO;
import com.sazare.vo.QuestionVO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static com.sazare.util.QuestionVOConverter.toQuestionVO;
import static com.sazare.util.QuestionVOConverter.toQuestionVOFromRows;

@Service
public class QuestionServiceImpl implements QuestionService {

    private final QuestionMapper questionMapper;
    private final QuestionAnswerMapper questionAnswerMapper;
    private final TagMapper tagMapper;
    private final ReviewCycleQuestionMapper reviewCycleQuestionMapper;
    private final QuestionEmbeddingService questionEmbeddingService;
    private final QuestionGenerationService questionGenerationService;
    private final QuestionEditingService questionEditingService;
    private final QuestionAnswerScoringService answerScoringService;

    public QuestionServiceImpl(
            QuestionMapper questionMapper,
            QuestionAnswerMapper questionAnswerMapper,
            TagMapper tagMapper,
            ReviewCycleQuestionMapper reviewCycleQuestionMapper,
            QuestionEmbeddingService questionEmbeddingService,
            QuestionGenerationService questionGenerationService,
            QuestionEditingService questionEditingService,
            QuestionAnswerScoringService answerScoringService
    ) {
        this.questionMapper = questionMapper;
        this.questionAnswerMapper = questionAnswerMapper;
        this.tagMapper = tagMapper;
        this.reviewCycleQuestionMapper = reviewCycleQuestionMapper;
        this.questionEmbeddingService = questionEmbeddingService;
        this.questionGenerationService = questionGenerationService;
        this.questionEditingService = questionEditingService;
        this.answerScoringService = answerScoringService;
    }

    @Override
    public List<QuestionVO> generateQuestionsByAi(AiQuestionGenerationRequest request) {
        return questionGenerationService.generateQuestions(request);
    }

    @Override
    public QuestionVO generateArticleByAi(AiArticleGenerationRequest request) {
        return questionGenerationService.generateArticle(request);
    }

    @Override
    public QuestionEmbeddingBackfillVO backfillQuestionEmbeddings(QuestionEmbeddingBackfillRequest request) {
        return questionEmbeddingService.backfill(request.batchSize());
    }

    @Override
    public QuestionVO createQuestion(QuestionCreateRequest request) {
        return questionEditingService.create(request);
    }

    @Override
    public PageVO<QuestionVO> listQuestions(QuestionQueryRequest request) {
        QuestionQueryRequest normalizedRequest = normalizeQueryRequest(request);
        long total = questionMapper.countQuestions(normalizedRequest);
        if (total == 0) {
            return new PageVO<>(List.of(), normalizedRequest.page(), normalizedRequest.size(), 0);
        }

        long offset = (long) (normalizedRequest.page() - 1) * normalizedRequest.size();
        List<Long> questionIds = questionMapper.selectQuestionIds(normalizedRequest, normalizedRequest.size(), offset);
        if (questionIds.isEmpty()) {
            return new PageVO<>(List.of(), normalizedRequest.page(), normalizedRequest.size(), total);
        }

        List<QuestionVO> items = loadQuestionVOs(questionIds);
        return new PageVO<>(items, normalizedRequest.page(), normalizedRequest.size(), total);
    }

    @Override
    public List<QuestionVO> getRandomQuestions(QuestionQueryRequest request, int count) {
        QuestionQueryRequest normalizedRequest = normalizeQueryRequest(request);
        List<Long> questionIds = questionMapper.selectRandomQuestionIds(normalizedRequest, count);
        if (questionIds.isEmpty()) {
            return List.of();
        }

        return loadQuestionVOs(questionIds).stream()
                .map(this::hideArticleAnswers)
                .toList();
    }

    @Override
    public QuestionVO getQuestion(Long id) {
        Question question = loadExistingQuestion(id);
        return toQuestionVO(
                question,
                tagMapper.selectEnabledTagsByQuestionId(id),
                questionAnswerMapper.selectActiveAnswersByQuestionId(id)
        );
    }

    @Override
    public QuestionVO updateQuestion(Long id, QuestionUpdateRequest request) {
        return questionEditingService.update(loadExistingQuestion(id), request);
    }

    @Override
    @Transactional
    public void updateQuestionEnabled(Long id, QuestionEnabledRequest request) {
        if (!request.enabled()) {
            ensureNotInProgressReview(id, "停用");
        }
        int updatedRows = questionMapper.updateEnabled(id, request.enabled(), LocalDateTime.now());
        if (updatedRows == 0) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "题目不存在或已删除");
        }
    }

    @Override
    @Transactional
    public void deleteQuestion(Long id) {
        ensureNotInProgressReview(id, "删除");
        int updatedRows = questionMapper.logicalDelete(id, LocalDateTime.now());
        if (updatedRows == 0) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "题目不存在或已删除");
        }
    }

    @Override
    public AnswerReviewVO submitAnswer(Long questionId, AiAnswerScoringRequest request) {
        return answerScoringService.submitAnswer(questionId, request);
    }

    private void ensureNotInProgressReview(Long questionId, String action) {
        if (reviewCycleQuestionMapper.existsInProgressCycleByQuestionId(questionId)) {
            throw new BusinessException(
                    ErrorCode.BUSINESS_ERROR,
                    "题目正在复习周期中，不能" + action
            );
        }
    }

    /**
     * 随机练习时隐藏文章题参考答案，避免作答前直接看到译文。
     */
    private QuestionVO hideArticleAnswers(QuestionVO question) {
        if (!TranslationDirection.fromQuestionType(question.questionType()).isArticle(question.questionType())) {
            return question;
        }
        return new QuestionVO(
                question.id(),
                question.questionType(),
                question.sourceText(),
                question.contextText(),
                question.level(),
                question.difficulty(),
                question.grammarPoint(),
                question.spoken(),
                question.business(),
                question.exam(),
                question.sourceType(),
                question.enabled(),
                question.tags(),
                List.of(),
                question.createdAt(),
                question.updatedAt()
        );
    }

    private List<QuestionVO> loadQuestionVOs(List<Long> questionIds) {
        List<Question> questions = questionMapper.selectQuestionsByIds(questionIds);
        Map<Long, List<QuestionTagRow>> tagsByQuestionId = tagMapper.selectEnabledTagsByQuestionIds(questionIds)
                .stream()
                .collect(Collectors.groupingBy(
                        QuestionTagRow::getQuestionId,
                        LinkedHashMap::new,
                        Collectors.toList()
                ));
        Map<Long, List<QuestionAnswer>> answersByQuestionId = questionAnswerMapper.selectActiveAnswersByQuestionIds(questionIds)
                .stream()
                .collect(Collectors.groupingBy(
                        QuestionAnswer::getQuestionId,
                        LinkedHashMap::new,
                        Collectors.toList()
                ));

        return questions.stream()
                .map(question -> toQuestionVOFromRows(
                        question,
                        tagsByQuestionId.getOrDefault(question.getId(), List.of()),
                        answersByQuestionId.getOrDefault(question.getId(), List.of())
                ))
                .toList();
    }

    private QuestionQueryRequest normalizeQueryRequest(QuestionQueryRequest request) {
        return new QuestionQueryRequest(
                request.learningMode(),
                request.questionType(),
                request.level(),
                request.difficulty(),
                normalizeQueryTagCodes(request.tagCodes()),
                request.spoken(),
                request.business(),
                request.exam(),
                request.sourceType(),
                request.enabled(),
                request.page(),
                request.size(),
                request.id(),
                request.keyword()
        );
    }

    /**
     * 兼容前端以逗号拼接的多值参数，拆分后去重并保持原有顺序。
     */
    private List<String> normalizeQueryTagCodes(List<String> tagCodes) {
        if (tagCodes == null || tagCodes.isEmpty()) {
            return List.of();
        }

        List<String> normalizedCodes = tagCodes.stream()
                .flatMap(tagCode -> List.of(tagCode.split(",")).stream())
                .map(String::trim)
                .collect(Collectors.toCollection(LinkedHashSet::new))
                .stream()
                .toList();
        if (normalizedCodes.stream().anyMatch(String::isBlank)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "tagCodes 不能包含空值");
        }
        return normalizedCodes;
    }

    private Question loadExistingQuestion(Long id) {
        Question question = questionMapper.selectQuestionById(id);
        if (question == null) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "题目不存在或已删除");
        }
        return question;
    }
}
