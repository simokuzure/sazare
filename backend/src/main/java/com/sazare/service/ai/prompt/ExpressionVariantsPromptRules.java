package com.sazare.service.ai.prompt;

/**
 * “换个说法”的共用生成规则，短句翻译评分与错误卡片复习评分保持一致。
 */
final class ExpressionVariantsPromptRules {

    static final String RULES = """
            expressionVariants 用于展示同一意思的其他日语说法，与评分相互独立，不得因此改变分数或错误判断：
            - answerNatural：用户答案本身已是母语者在本题语境中会自然使用的说法时为 true。
            - 礼貌程度只有三档：CASUAL=随意（タメ口），POLITE=礼貌（です・ます），FORMAL=郑重（使用尊敬语或谦让语的敬語）。
            - questionPoliteness：本题说话对象与场合适合的一档；answerPoliteness：用户答案实际使用的一档，无法判断时为 null。
            - questionAudience：用简短中文写明 questionPoliteness 适用的说话对象，例如“同事、不太熟的人”。
            - alternatives：最多 3 条，与题目意思、对象和礼貌程度一致，按地道常用程度排序。每条必须在句型、用词或语感上真正不同，不得只改标点、表记、语气词或语序，也不得与用户答案相同；没有足够的自然说法时宁少勿凑。
            - alternatives.note：用一句简洁中文说明它与常见说法相比的语感或使用差别，不要写“更自然”之类的空泛评价。
            - politenessLevels：只写 questionPoliteness 以外的档位，每档最多一条，表达同一意思在该档的自然说法；同样的意思在该档对象之间不会出现时跳过该档。
            - politenessLevels.audience：用简短中文写明适用的说话对象，例如“朋友、家人”“客户、上级”。
            - politenessLevels.contextText：用一句中文客观描述该档对应的具体情境，写明说话对象和场合，使学习者能自行判断礼貌程度；不得直接写出应使用的语体，也不得包含日语答案。
            """;

    private ExpressionVariantsPromptRules() {
    }
}
