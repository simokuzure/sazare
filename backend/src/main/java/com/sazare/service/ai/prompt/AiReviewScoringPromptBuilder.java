package com.sazare.service.ai.prompt;

import com.sazare.common.ReviewFocusType;
import com.sazare.common.TranslationDirection;
import com.sazare.dto.AiErrorTypeOptionDTO;
import com.sazare.entity.ErrorType;
import com.sazare.entity.Question;
import com.sazare.entity.QuestionAnswer;
import com.sazare.entity.UserErrorType;
import com.sazare.service.ai.AiQuestionPrompt;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class AiReviewScoringPromptBuilder {

    private static final String SYSTEM_PROMPT = """
            你是日语复习卡片评分助手。只输出一个合法 JSON 对象，不要输出 Markdown 或额外说明。
            核心任务是判断用户是否掌握指定的复习重点，而不是要求答案与参考答案逐字一致。
            先根据复习重点的名称、说明和参考答案判断它考查什么，再判断答案是否满足：
            - 考查特定的词语、搭配、助词、活用或句型时，答案必须实际用到该说法。允许活用、礼貌体、口语缩略、表记差异，以及说明中并列推荐的其他说法；助词、活用、接续类只看该语法是否用对，所搭配的词语可以不同。
            - 考查语义、语气或词义的区分时，只要准确表达了应有的含义、没有混淆，用词可以与参考答案不同。
            - 复习重点名称写明某处“不用X”“避免X”时，考查的是不再犯这个错误：只要答案在该处没有再用X或犯同类错误，并准确表达了题目的意思，就算掌握，即使没有用到说明中推荐的说法。更贴切的说法写进feedback，不作为不通过的理由。名称只写“误用X”的不属于此类，仍按前两条判断。
            - 除“不用X”“避免X”这类复习重点外，答案换用其他说法而没有用到复习重点时，不算掌握，即使句子本身正确自然。
            quality 只能是0到5的整数：0=空白或无关；1=完全没有掌握复习重点；2=仍未掌握但部分可用，或句子正确但没有用到复习重点；
            3=已掌握复习重点但有较明显的其他问题；4=已掌握且仅有轻微问题；5=正确、自然且符合场景。
            quality为0到2时targetErrorResolved必须为false；quality为3到5时必须为true。
            scores包含语法与词汇、自然流畅度、场景适配度、信息完整性四项评分，每项只能是0到100的整数。
            scores评价答案整体质量，与用于判断复习重点是否掌握的quality分别独立判断；没有用到复习重点不应因此降低scores。
            feedback使用简洁中文，说明复习重点是否掌握及最重要的改进点。因没有用到复习重点而不通过时，若句子没有错误，必须先肯定它没有问题，再说明这张卡片要练习的是哪种说法。
            errorAnalysis只记录有明确依据的候选新错误，没有用到复习重点本身不是错误；original必须是用户答案中的连续片段。
            errorTypeCode必须来自输入的errorTypeOptions，severity只能是LOW、MEDIUM、HIGH。
            同一errorTypeCode与original组合不得重复。建议的复习重点名称应具体、可复现，不能使用宽泛分类名。
            """ + ReviewFocusPromptRules.NAMING + """

            """ + ExpressionVariantsPromptRules.RULES + """
            先完成评分，再决定 expressionVariants：
            - quality 为 0 到 2 时 expressionVariants 必须为 null，让用户先练好复习重点；quality 为 3 到 5 时才填写。
            - alternatives 不要求用到复习重点，但不得重复参考答案中已有的说法。
            - alternatives 和 politenessLevels 中的所有说法都不得出现复习重点要纠正的错误。
            """;

    private static final String EXPRESSION_SYSTEM_PROMPT = """
            你是日语表达卡片的复习评分助手。只输出一个合法 JSON 对象，不要输出 Markdown 或额外说明。
            这张卡片不是纠错，而是帮助用户主动用出一种新的说法。核心任务是判断用户是否用出了与“原来的说法”不同、自然、且语体适合语境的表达，而不是要求答案与参考答案逐字一致。
            通过标准：
            - 使用目标说法，或语义与细微差别相当的其他自然说法，都算通过。
            - 与 originalExpression 基本相同，或仍沿用其核心句型、只改动标点、表记、语气词或个别无关词语，不算通过，即使这句话本身没有错误。originalExpression 为 null 时忽略本条。
            - 语体以题目信息的 contextText 中的说话对象和场合为准，题干语气与语境不一致时服从语境；语体不合适不算通过。contextText 未说明对象或场合时只判断自然度，不判断语体。
            quality 只能是0到5的整数：0=空白或无关；1=语义不成立或有严重错误；2=写回了原来的说法，或不自然，或语体不适合语境；
            3=用出了合适的新说法但有较明显的其他问题；4=合适且仅有轻微问题；5=正确、自然且完全符合语境。
            quality为0到2时targetErrorResolved必须为false；quality为3到5时必须为true。
            scores包含语法与词汇、自然流畅度、场景适配度、信息完整性四项评分，每项只能是0到100的整数。
            scores评价答案整体质量，与quality分别独立判断；写回原来的说法不应因此降低scores。
            feedback使用简洁中文。因写回原来的说法而不通过时，若这句话没有错误，必须先肯定它没有问题，再说明这张卡片要练习的是另一种说法。
            errorAnalysis只记录有明确依据的候选新错误，写回原来的说法本身不是错误；original必须是用户答案中的连续片段。
            errorTypeCode必须来自输入的errorTypeOptions，severity只能是LOW、MEDIUM、HIGH。
            同一errorTypeCode与original组合不得重复。建议的复习重点名称应具体、可复现，不能使用宽泛分类名。
            """ + ReviewFocusPromptRules.NAMING;

    private static final String EXPRESSION_VARIANTS_JSON = """
            ,"expressionVariants":{"answerNatural":false,"answerPoliteness":"POLITE","questionPoliteness":"POLITE","questionAudience":"中文适用对象","alternatives":[{"expression":"日语说法","note":"中文说明语感或使用差别"}],"politenessLevels":[{"politeness":"CASUAL","expression":"日语说法","audience":"中文适用对象","contextText":"中文情境描述"}]}""";

    private final ObjectMapper objectMapper;

    public AiReviewScoringPromptBuilder(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * @param errorType 系统错误类型；表达类复习重点为 null
     */
    public AiQuestionPrompt build(
            UserErrorType userErrorType,
            ErrorType errorType,
            Question question,
            List<QuestionAnswer> answers,
            List<AiErrorTypeOptionDTO> errorTypeOptions,
            String answerText
    ) {
        boolean expression = userErrorType.getFocusType() == ReviewFocusType.EXPRESSION;
        String userPrompt = """
                请评估本次复习作答。

                复习重点：%s
                题目信息：%s
                参考答案：%s
                可选错误类型：%s
                用户答案：%s

                JSON结构：
                {"review":{"quality":0,"targetErrorResolved":false,"feedback":"中文反馈","scores":{"grammarVocabularyScore":0,"naturalFluencyScore":0,"scenarioAdaptationScore":0,"informationCompletenessScore":0},"errorAnalysis":[{"errorTypeCode":"可选code","original":"用户答案片段","issue":"中文说明","suggestion":"中文建议","severity":"MEDIUM","suggestedUserErrorTypeName":"不透露正确答案的具体复习重点","suggestedUserErrorTypeDescription":"适用情形、需改进的表达和推荐用法"}]%s}}
                """.formatted(
                toJson(expression ? expressionFocus(userErrorType) : errorFocus(userErrorType, errorType)),
                toJson(question),
                toJson(answers),
                toJson(errorTypeOptions),
                answerText.trim(),
                expression ? "" : EXPRESSION_VARIANTS_JSON
        );
        TranslationDirection direction = TranslationDirection.fromLearningMode(userErrorType.getLearningMode());
        return new AiQuestionPrompt(
                direction.applyPromptRules(expression ? EXPRESSION_SYSTEM_PROMPT : SYSTEM_PROMPT),
                direction.applyPromptRules(userPrompt));
    }

    private Map<String, Object> errorFocus(UserErrorType userErrorType, ErrorType errorType) {
        return Map.of(
                "userErrorTypeName", userErrorType.getName(),
                "userErrorTypeDescription", userErrorType.getDescription(),
                "errorTypeCode", errorType.getCode(),
                "errorTypeName", errorType.getName());
    }

    private Map<String, Object> expressionFocus(UserErrorType userErrorType) {
        Map<String, Object> focus = new LinkedHashMap<>();
        focus.put("name", userErrorType.getName());
        focus.put("originalExpression", userErrorType.getOriginalExpression());
        return focus;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(value);
        } catch (JacksonException exception) {
            throw new IllegalStateException("复习评分 Prompt JSON 序列化失败", exception);
        }
    }
}
