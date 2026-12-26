package com.sazare.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 创建表达类复习卡片。
 *
 * @param targetExpression       希望掌握的说法，作为复习题主答案
 * @param alternativeExpressions 与目标说法等价的其他说法，作为参考答案
 * @param originalExpression     用户原来的说法，复习时写回它不算通过；未知时为空
 * @param contextText            使用语境；为空时沿用原题语境
 * @param reviewSourceText       复习题面；为空时沿用原题或所选原句，纯日语纠错必填
 */
public record ReviewCardCreateRequest(
        @NotBlank(message = "复习重点不能为空")
        @Size(max = 128, message = "复习重点长度不能超过 128")
        String name,

        @NotBlank(message = "目标日语表达不能为空")
        @Size(max = 2000, message = "目标日语表达长度不能超过 2000")
        String targetExpression,

        @Size(max = 5, message = "其他说法最多 5 条")
        List<@NotBlank(message = "其他说法不能包含空值")
        @Size(max = 2000, message = "其他说法长度不能超过 2000") String> alternativeExpressions,

        @Size(max = 5000, message = "原来的说法长度不能超过 5000")
        String originalExpression,

        @Size(max = 1000, message = "使用语境长度不能超过 1000")
        String contextText,

        @Min(value = 0, message = "中文原句索引不能小于 0")
        Integer sourceSegmentIndex,

        @Size(max = 1000, message = "复习题中文长度不能超过 1000")
        String reviewSourceText
) {
    public ReviewCardCreateRequest {
        alternativeExpressions = alternativeExpressions == null ? List.of() : alternativeExpressions;
    }

    public ReviewCardCreateRequest(String name, String targetExpression, Integer sourceSegmentIndex,
                                   String reviewSourceText) {
        this(name, targetExpression, null, null, null, sourceSegmentIndex, reviewSourceText);
    }
}
