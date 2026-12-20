package com.sazare.service;

import com.sazare.config.ReviewTagEnrichmentConfig;
import com.sazare.dto.AiQuestionTagOptionDTO;
import com.sazare.entity.Question;
import com.sazare.entity.Tag;
import com.sazare.event.ReviewQuestionTagEnrichmentRequestedEvent;
import com.sazare.mapper.QuestionMapper;
import com.sazare.mapper.QuestionTagMapper;
import com.sazare.service.ai.AiQuestionPrompt;
import com.sazare.service.ai.AiReviewQuestionClient;
import com.sazare.service.ai.client.AiProviderHttpException;
import com.sazare.service.ai.prompt.AiReviewTagPromptBuilder;
import com.sazare.service.ai.validation.ReviewAiResponseValidator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Duration;
import java.time.Instant;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import static com.sazare.util.TagHierarchyUtils.secondLevelTags;

@Service
public class ReviewQuestionTagEnrichmentService {

    private static final Logger log = LoggerFactory.getLogger(ReviewQuestionTagEnrichmentService.class);
    private static final String TAG_TYPE_SCENE = "SCENE";
    private static final String TAG_TYPE_FUNCTION = "FUNCTION";
    private static final int MAX_ATTEMPTS = 3;
    // 不超过补全线程池的队列容量（100），避免启动补偿时任务被拒绝。
    private static final int RESUME_BATCH_SIZE = 50;
    private static final List<Duration> RETRY_DELAYS = List.of(
            Duration.ofMinutes(1),
            Duration.ofMinutes(3)
    );

    private final TaskExecutor taskExecutor;
    private final TaskScheduler taskScheduler;
    private final QuestionMapper questionMapper;
    private final QuestionTagMapper questionTagMapper;
    private final DictionaryCacheService dictionaryCacheService;
    private final AiReviewTagPromptBuilder promptBuilder;
    private final AiReviewQuestionClient questionClient;
    private final ReviewAiResponseValidator responseValidator;
    private final ReviewQuestionTagWriter tagWriter;
    private final Set<Long> inFlightQuestionIds = ConcurrentHashMap.newKeySet();

    public ReviewQuestionTagEnrichmentService(
            @Qualifier(ReviewTagEnrichmentConfig.EXECUTOR_BEAN_NAME) TaskExecutor taskExecutor,
            @Qualifier(ReviewTagEnrichmentConfig.SCHEDULER_BEAN_NAME) TaskScheduler taskScheduler,
            QuestionMapper questionMapper,
            QuestionTagMapper questionTagMapper,
            DictionaryCacheService dictionaryCacheService,
            AiReviewTagPromptBuilder promptBuilder,
            AiReviewQuestionClient questionClient,
            ReviewAiResponseValidator responseValidator,
            ReviewQuestionTagWriter tagWriter
    ) {
        this.taskExecutor = taskExecutor;
        this.taskScheduler = taskScheduler;
        this.questionMapper = questionMapper;
        this.questionTagMapper = questionTagMapper;
        this.dictionaryCacheService = dictionaryCacheService;
        this.promptBuilder = promptBuilder;
        this.questionClient = questionClient;
        this.responseValidator = responseValidator;
        this.tagWriter = tagWriter;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onTagEnrichmentRequested(ReviewQuestionTagEnrichmentRequestedEvent event) {
        requestEnrichment(event.questionId());
    }

    /**
     * 云端按请求计费时，响应返回后 CPU 会被限流，实例也可能随时缩容，
     * 后台补全和延迟重试都可能中途丢失。每次启动重新补全遗漏的复习题作为补偿：
     * 冷启动由用户请求触发，补全可以和随后的请求一起获得 CPU。
     * 放到线程池里执行，避免数据库不可用时拖慢或阻断启动。
     */
    @EventListener(ApplicationReadyEvent.class)
    public void resumePendingEnrichments() {
        try {
            taskExecutor.execute(this::requestPendingEnrichments);
        } catch (RuntimeException exception) {
            log.warn("复习题标签补全补偿任务提交失败: reason={}", exception.toString());
        }
    }

    private void requestPendingEnrichments() {
        try {
            List<Long> questionIds = questionMapper.selectUntaggedReviewDerivedQuestionIds(RESUME_BATCH_SIZE);
            if (questionIds.isEmpty()) {
                return;
            }
            log.info("启动补偿：重新补全 {} 道缺少标签的复习题", questionIds.size());
            questionIds.forEach(this::requestEnrichment);
        } catch (RuntimeException exception) {
            log.warn("查询缺少标签的复习题失败，本次启动跳过补偿: reason={}", exception.toString());
        }
    }

    private void requestEnrichment(Long questionId) {
        if (!inFlightQuestionIds.add(questionId)) {
            return;
        }
        submitAttempt(questionId, 1);
    }

    private void submitAttempt(Long questionId, int attempt) {
        try {
            taskExecutor.execute(() -> enrich(questionId, attempt));
        } catch (RuntimeException exception) {
            handleFailure(questionId, attempt, exception);
        }
    }

    private void enrich(Long questionId, int attempt) {
        try {
            Question question = questionMapper.selectQuestionById(questionId);
            if (question == null || questionTagMapper.countByQuestionId(questionId) > 0) {
                finish(questionId);
                return;
            }

            List<Tag> sceneTags = secondLevelTags(dictionaryCacheService.getEnabledTagsByType(TAG_TYPE_SCENE));
            List<Tag> functionTags = secondLevelTags(dictionaryCacheService.getEnabledTagsByType(TAG_TYPE_FUNCTION));
            if (sceneTags.isEmpty()) {
                throw new IllegalStateException("复习题标签补全缺少可用场景标签");
            }
            Map<String, Tag> allowedTagsByCode = new LinkedHashMap<>();
            sceneTags.forEach(tag -> allowedTagsByCode.put(tag.getCode(), tag));
            functionTags.forEach(tag -> allowedTagsByCode.put(tag.getCode(), tag));

            List<AiQuestionTagOptionDTO> sceneTagOptions = toTagOptions(sceneTags);
            List<AiQuestionTagOptionDTO> functionTagOptions = toTagOptions(functionTags);
            AiQuestionPrompt prompt = promptBuilder.build(question, sceneTagOptions, functionTagOptions);
            List<String> tagCodes = responseValidator.parseTagCodes(
                    questionClient.classifyTags(prompt, sceneTagOptions, functionTagOptions),
                    sceneTags.stream().map(Tag::getCode).collect(Collectors.toSet()),
                    allowedTagsByCode.keySet());
            List<Long> tagIds = tagCodes.stream()
                    .map(String::trim)
                    .map(allowedTagsByCode::get)
                    .map(Tag::getId)
                    .toList();

            boolean saved = tagWriter.saveIfUntagged(questionId, tagIds);
            if (saved) {
                log.info("复习题标签后台补全成功: questionId={}, attempt={}", questionId, attempt);
            }
            finish(questionId);
        } catch (RuntimeException exception) {
            handleFailure(questionId, attempt, exception);
        }
    }

    private void handleFailure(Long questionId, int attempt, RuntimeException exception) {
        if (!isRetryable(exception)) {
            finish(questionId);
            log.error("复习题标签后台补全失败，不再重试: questionId={}, attempt={}", questionId, attempt, exception);
            return;
        }
        if (attempt >= MAX_ATTEMPTS) {
            finish(questionId);
            log.error("复习题标签后台补全最终失败: questionId={}, attempts={}", questionId, attempt, exception);
            return;
        }

        Duration retryDelay = RETRY_DELAYS.get(attempt - 1);
        try {
            taskScheduler.schedule(
                    () -> submitAttempt(questionId, attempt + 1),
                    Instant.now().plus(retryDelay)
            );
            log.warn(
                    "复习题标签后台补全失败，已安排重试: questionId={}, attempt={}, retryDelaySeconds={}",
                    questionId,
                    attempt,
                    retryDelay.toSeconds()
            );
        } catch (RuntimeException schedulingException) {
            finish(questionId);
            schedulingException.addSuppressed(exception);
            log.error(
                    "复习题标签后台重试调度失败: questionId={}, attempt={}",
                    questionId,
                    attempt,
                    schedulingException
            );
        }
    }

    private boolean isRetryable(Throwable exception) {
        for (Throwable current = exception; current != null; current = current.getCause()) {
            if (current instanceof AiProviderHttpException providerException) {
                int statusCode = providerException.getStatusCode();
                return statusCode == 429 || statusCode >= 500 && statusCode <= 599;
            }
            if (current instanceof IOException) {
                return true;
            }
            if (current instanceof InterruptedException) {
                return false;
            }
        }
        return false;
    }

    private List<AiQuestionTagOptionDTO> toTagOptions(List<Tag> tags) {
        return tags.stream()
                .map(tag -> new AiQuestionTagOptionDTO(tag.getCode(), tag.getName(), tag.getDescription()))
                .toList();
    }

    private void finish(Long questionId) {
        inFlightQuestionIds.remove(questionId);
    }
}
