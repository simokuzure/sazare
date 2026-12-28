package com.sazare.service.ai.client;

import com.sazare.service.ai.AiQuestionPrompt;
import com.sazare.service.ai.AiReviewScoringClient;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class MockAiReviewScoringClient implements AiReviewScoringClient {

    private final ObjectMapper objectMapper;

    public MockAiReviewScoringClient(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public String scoreAnswer(AiQuestionPrompt prompt) {
        boolean english = prompt.systemPrompt().startsWith("The source language");
        try {
            Map<String, Object> review = new LinkedHashMap<>();
            review.put("quality", 4);
            review.put("targetErrorResolved", true);
            review.put("feedback", english
                    ? "The review focus has been mastered and the expression is mostly natural."
                    : "复习重点已经掌握，表达基本自然。");
            review.put("scores", Map.of(
                    "grammarVocabularyScore", 84,
                    "naturalFluencyScore", 82,
                    "scenarioAdaptationScore", 80,
                    "informationCompletenessScore", 86
            ));
            review.put("errorAnalysis", List.of());
            if (prompt.systemPrompt().contains("expressionVariants 用于")) {
                review.put("expressionVariants", MockExpressionVariants.create("少しお時間をいただけますか。", english));
            }
            return objectMapper.writeValueAsString(Map.of("review", review));
        } catch (JacksonException exception) {
            throw new IllegalStateException("Mock 复习评分 JSON 序列化失败", exception);
        }
    }
}
