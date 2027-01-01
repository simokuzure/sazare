package com.sazare.vo;

import com.sazare.common.ReviewFocusType;
import java.util.List;

public record ChatImportAnalysisVO(
        List<Integer> checkedUserMessageIds,
        List<Candidate> candidates
) {
    public record Evidence(int messageId, String originalText) { }

    /**
     * @param focusType   ERROR 生成错误卡片，EXPRESSION 生成表达卡片
     * @param errorTypeId 错误分类；表达候选也会给出，供用户改成错误卡片时使用
     */
    public record Candidate(
            ReviewFocusType focusType,
            Long errorTypeId,
            String name,
            String description,
            String severity,
            List<Evidence> evidence,
            String correctedExpression,
            String reviewSourceText,
            String referenceAnswer
    ) { }
}
