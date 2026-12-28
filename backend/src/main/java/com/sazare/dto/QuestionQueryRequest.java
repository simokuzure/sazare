package com.sazare.dto;

import com.sazare.common.TranslationDirection;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

public record QuestionQueryRequest(
        @Pattern(
                regexp = TranslationDirection.LEARNING_MODE_PATTERN,
                message = "learningMode 只能是 ZH_TO_JA 或 EN_TO_JA"
        )
        String learningMode,

        @Pattern(
                regexp = TranslationDirection.QUESTION_TYPE_PATTERN,
                message = "questionType 不合法"
        )
        String questionType,

        @Pattern(regexp = "N5|N4|N3|N2|N1", message = "level 只能是 N5、N4、N3、N2、N1")
        String level,

        @Min(value = 1, message = "difficulty 必须在 1 到 5 之间")
        @Max(value = 5, message = "difficulty 必须在 1 到 5 之间")
        Integer difficulty,

        List<String> tagCodes,

        Boolean spoken,

        Boolean business,

        Boolean exam,

        @Pattern(regexp = "AI|MANUAL|REVIEW_DERIVED", message = "sourceType 只能是 AI、MANUAL 或 REVIEW_DERIVED")
        String sourceType,

        Boolean enabled,

        @Min(value = 1, message = "page 必须大于等于 1")
        Integer page,

        @Min(value = 1, message = "size 必须在 1 到 100 之间")
        @Max(value = 100, message = "size 必须在 1 到 100 之间")
        Integer size,

        @Min(value = 1, message = "id 必须大于等于 1")
        Long id,

        @Size(max = 100, message = "keyword 不能超过 100 个字符")
        String keyword
) {
    public QuestionQueryRequest {
        learningMode = learningMode == null || learningMode.isBlank() ? null : learningMode.trim();
        questionType = questionType == null || questionType.isBlank() ? null : questionType.trim();
        level = level == null || level.isBlank() ? null : level.trim();
        sourceType = sourceType == null || sourceType.isBlank() ? null : sourceType.trim();
        page = page == null ? 1 : page;
        size = size == null ? 20 : size;
        keyword = keyword == null || keyword.isBlank() ? null : keyword.trim();
    }

    public Long getId() {
        return id;
    }

    public String getKeyword() {
        return keyword;
    }

    public String getLearningMode() {
        return learningMode;
    }

    public String getQuestionType() {
        return questionType;
    }

    public List<String> getQuestionTypes() {
        if (questionType != null) {
            return List.of(questionType);
        }
        if (learningMode == null) {
            return List.of();
        }
        TranslationDirection direction = TranslationDirection.fromLearningMode(learningMode);
        return List.of(direction.shortQuestionType(), direction.articleQuestionType());
    }

    public String getLevel() {
        return level;
    }

    public Integer getDifficulty() {
        return difficulty;
    }

    public List<String> getTagCodes() {
        return tagCodes;
    }

    public Boolean getSpoken() {
        return spoken;
    }

    public Boolean getBusiness() {
        return business;
    }

    public Boolean getExam() {
        return exam;
    }

    public String getSourceType() {
        return sourceType;
    }

    public Boolean getEnabled() {
        return enabled;
    }

    public Integer getPage() {
        return page;
    }

    public Integer getSize() {
        return size;
    }
}
