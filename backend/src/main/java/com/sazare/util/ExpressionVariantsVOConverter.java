package com.sazare.util;

import com.sazare.dto.AiExpressionVariantsDTO;
import com.sazare.entity.QuestionAnswer;
import com.sazare.vo.ExpressionVariantsVO;
import com.sazare.vo.ExpressionVariantsVO.AlternativeVO;
import com.sazare.vo.ExpressionVariantsVO.PolitenessVariantVO;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class ExpressionVariantsVOConverter {

    private ExpressionVariantsVOConverter() {
    }

    /**
     * 本题所在档不由 AI 重复生成，直接取第一条同语体说法，没有时退回标准答案。
     *
     * @param errorFree 本次作答没有发现错误；有错误时不提示“已经很自然”
     */
    public static ExpressionVariantsVO toVO(
            AiExpressionVariantsDTO variants,
            boolean errorFree,
            List<QuestionAnswer> standardAnswers
    ) {
        if (variants == null) {
            return null;
        }
        List<PolitenessVariantVO> politenessLevels = new ArrayList<>();
        if (!variants.politenessLevels().isEmpty()) {
            String currentExpression = variants.alternatives().isEmpty()
                    ? standardAnswers.getFirst().getAnswerText()
                    : variants.alternatives().getFirst().expression();
            politenessLevels.add(new PolitenessVariantVO(
                    variants.questionPoliteness(), currentExpression, variants.questionAudience(), null, true));
            variants.politenessLevels().forEach(item -> politenessLevels.add(new PolitenessVariantVO(
                    item.politeness(), item.expression(), item.audience(), item.contextText(), false)));
            politenessLevels.sort(Comparator.comparing(PolitenessVariantVO::politeness));
        }
        return new ExpressionVariantsVO(
                variants.answerNatural() && errorFree,
                variants.answerPoliteness(),
                variants.alternatives().stream()
                        .map(item -> new AlternativeVO(item.expression(), item.note()))
                        .toList(),
                List.copyOf(politenessLevels));
    }
}
