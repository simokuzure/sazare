package com.sazare.dto;

import com.sazare.common.PolitenessLevel;

import java.util.List;

/**
 * 评分时一并生成的“换个说法”，已经过后端规范化。
 *
 * @param questionPoliteness 本题语境适合的礼貌程度；为 null 时 politenessLevels 为空
 * @param politenessLevels   本题之外其他礼貌程度的说法，按从随意到郑重排列
 */
public record AiExpressionVariantsDTO(
        boolean answerNatural,
        PolitenessLevel answerPoliteness,
        PolitenessLevel questionPoliteness,
        String questionAudience,
        List<Alternative> alternatives,
        List<PolitenessVariant> politenessLevels
) {
    public record Alternative(String expression, String note) {
    }

    public record PolitenessVariant(
            PolitenessLevel politeness,
            String expression,
            String audience,
            String contextText
    ) {
    }
}
