package com.sazare.vo;

import com.sazare.common.PolitenessLevel;

import java.util.List;

public record ExpressionVariantsVO(
        boolean answerNatural,
        PolitenessLevel answerPoliteness,
        List<AlternativeVO> alternatives,
        List<PolitenessVariantVO> politenessLevels
) {
    public record AlternativeVO(String expression, String note) {
    }

    /**
     * @param contextText 该礼貌程度对应的语境，加入复习卡片时使用；本题所在档为 null，沿用原题语境
     * @param current     是否为本题语境适合的礼貌程度
     */
    public record PolitenessVariantVO(
            PolitenessLevel politeness,
            String expression,
            String audience,
            String contextText,
            boolean current
    ) {
    }
}
