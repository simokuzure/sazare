package com.sazare.dto;

import com.sazare.common.TranslationDirection;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.AssertTrue;

public record ReviewCardQueryRequest(
        @Pattern(regexp = "ACTIVE|MASTERED", message = "status 只能是 ACTIVE 或 MASTERED")
        String status,

        Boolean dueOnly,

        Boolean waitingOnly,

        @Min(value = 1, message = "page 必须大于等于 1")
        Integer page,

        @Min(value = 1, message = "size 必须在 1 到 100 之间")
        @Max(value = 100, message = "size 必须在 1 到 100 之间")
        Integer size,

        @Pattern(regexp = TranslationDirection.LEARNING_MODE_PATTERN, message = "learningMode 只能是 ZH_TO_JA 或 EN_TO_JA")
        String learningMode,

        @Pattern(regexp = "ERROR|EXPRESSION", message = "focusType 只能是 ERROR 或 EXPRESSION")
        String focusType
) {
    public ReviewCardQueryRequest {
        status = status == null || status.isBlank() ? "ACTIVE" : status.trim();
        dueOnly = dueOnly == null ? Boolean.FALSE : dueOnly;
        waitingOnly = waitingOnly == null ? Boolean.FALSE : waitingOnly;
        page = page == null ? 1 : page;
        size = size == null ? 20 : size;
        learningMode = learningMode == null || learningMode.isBlank() ? "ZH_TO_JA" : learningMode.trim();
        focusType = focusType == null || focusType.isBlank() ? null : focusType.trim();
    }

    public ReviewCardQueryRequest(String status, Boolean dueOnly, Integer page, Integer size) {
        this(status, dueOnly, false, page, size, "ZH_TO_JA", null);
    }

    public ReviewCardQueryRequest(String status, Boolean dueOnly, Integer page, Integer size, String learningMode) {
        this(status, dueOnly, false, page, size, learningMode, null);
    }

    @AssertTrue(message = "dueOnly 与 waitingOnly 不能同时为 true")
    public boolean isDueFilterValid() {
        return !dueOnly || !waitingOnly;
    }

    @AssertTrue(message = "waitingOnly 仅适用于 ACTIVE 状态")
    public boolean isWaitingStatusValid() {
        return !waitingOnly || "ACTIVE".equals(status);
    }

    public String getStatus() {
        return status;
    }

    public Boolean getDueOnly() {
        return dueOnly;
    }

    public Integer getPage() {
        return page;
    }

    public Integer getSize() {
        return size;
    }
}
