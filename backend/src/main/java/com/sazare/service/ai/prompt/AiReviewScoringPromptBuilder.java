package com.sazare.service.ai.prompt;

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
            这张卡片练习的是不再犯复习重点指出的错误，不是练习使用某一种指定的说法。核心任务是判断用户是否避开了这个错误，而不是要求答案与参考答案一致。
            先根据复习重点的名称和说明判断要避免的是什么错误，再判断答案：
            - 没有再犯这个错误或同类错误，并准确表达了题目的意思，就算掌握，无论用了哪种说法；换用其他词语、句型，或绕开原来出错的说法，都算掌握。
            - 名称和说明中的“应使用”“应该”“可以说”以及参考答案只是正确说法的举例，没有用到它们不能作为不通过的理由。更贴切的说法写进feedback。
            - 再次出现这个错误或同类错误，或者意思与题目不符，不算掌握。复习重点是区分语义、语气或词义时，仍然混淆就属于再犯。
            - 与这个错误无关、不影响题意的其他问题，不影响是否掌握，只影响quality在3到5之间的取值。
            quality 只能是0到5的整数：0=空白或无关；1=再犯了这个错误且大部分内容不可用；2=再犯了这个错误或同类错误，或意思与题目不符；
            3=没有再犯且意思准确，但有较明显的其他问题；4=没有再犯且仅有轻微问题；5=正确、自然且符合场景。
            quality为0到2时targetErrorResolved必须为false；quality为3到5时必须为true。
            scores包含语法与词汇、自然流畅度、场景适配度、信息完整性四项评分，每项只能是0到100的整数。
            scores评价答案整体质量，与用于判断复习重点是否掌握的quality分别独立判断。
            feedback使用简洁中文，说明是否避开了复习重点指出的错误及最重要的改进点。不通过时必须指出答案中再犯错误或意思不符的具体位置。
            errorAnalysis只记录有明确依据的候选新错误，与参考答案说法不同本身不是错误；original必须是用户答案中的连续片段。
            errorTypeCode必须来自输入的errorTypeOptions，severity只能是LOW、MEDIUM、HIGH。
            同一errorTypeCode与original组合不得重复。建议的复习重点名称应具体、可复现，不能使用宽泛分类名。
            """ + ReviewFocusPromptRules.NAMING + ReviewFocusPromptRules.ERROR_DESCRIPTION + """

            """ + ExpressionVariantsPromptRules.RULES + """
            先完成评分，再决定 expressionVariants：
            - quality 为 0 到 2 时 expressionVariants 必须为 null，让用户先改掉这个错误；quality 为 3 到 5 时才填写。
            - alternatives 不得重复参考答案中已有的说法。
            - alternatives 和 politenessLevels 中的所有说法都不得出现复习重点要纠正的错误。
            """;

    private static final String EXPRESSION_SYSTEM_PROMPT = """
            你是日语表达卡片的复习评分助手。只输出一个合法 JSON 对象，不要输出 Markdown 或额外说明。
            这张卡片不是纠错，而是帮助用户掌握一种想学会的说法。核心任务是判断用户是否正确用出了核心表达，而不是要求答案与参考答案逐字一致。
            """ + ReviewFocusPromptRules.CORE_EXPRESSION + """
            通过标准：
            - 答案必须正确用出核心表达。允许活用、时态、礼貌体、口语缩略、汉字或假名写法以及语序的变化；句子其余部分可以自由表达，其中不影响题意的小问题不影响是否通过。
            - 换用其他说法不算通过，即使它语义相同、正确自然，或出现在参考答案中。写回原来的说法同样不算通过。
            - 核心表达本身的活用、接续、助词或搭配用错，不算通过。
            - 语体以题目信息的 contextText 中的说话对象和场合为准，题干语气与语境不一致时服从语境；语体不合适不算通过。contextText 未说明对象或场合时只判断自然度，不判断语体。
            quality 只能是0到5的整数：0=空白或无关；1=语义不成立或有严重错误；2=没有用出核心表达，或核心表达用错，或不自然，或语体不适合语境；
            3=正确用出核心表达但有较明显的其他问题；4=正确用出核心表达且仅有轻微问题；5=正确、自然且完全符合语境。
            quality为0到2时targetErrorResolved必须为false；quality为3到5时必须为true。
            scores包含语法与词汇、自然流畅度、场景适配度、信息完整性四项评分，每项只能是0到100的整数。
            scores评价答案整体质量，与quality分别独立判断；没有用出核心表达不应因此降低scores。
            feedback使用简洁中文。因没有用出核心表达而不通过时，若这句话没有错误，必须先肯定它没有问题，再写出这张卡片要练习的说法。
            errorAnalysis只记录有明确依据的候选新错误，没有用出核心表达本身不是错误；original必须是用户答案中的连续片段。
            errorTypeCode必须来自输入的errorTypeOptions，severity只能是LOW、MEDIUM、HIGH。
            同一errorTypeCode与original组合不得重复。建议的复习重点名称应具体、可复现，不能使用宽泛分类名。
            """ + ReviewFocusPromptRules.NAMING + ReviewFocusPromptRules.ERROR_DESCRIPTION;

    private static final String EXPRESSION_VARIANTS_JSON = """
            ,"expressionVariants":{"answerNatural":false,"answerPoliteness":"POLITE","questionPoliteness":"POLITE","questionAudience":"中文适用对象","alternatives":[{"expression":"日语说法","note":"中文说明语感或使用差别"}],"politenessLevels":[{"politeness":"CASUAL","expression":"日语说法","audience":"中文适用对象","contextText":"中文情境描述"}]}""";

    private final ObjectMapper objectMapper;

    public AiReviewScoringPromptBuilder(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public AiQuestionPrompt build(
            UserErrorType userErrorType,
            ErrorType errorType,
            Question question,
            List<QuestionAnswer> answers,
            List<AiErrorTypeOptionDTO> errorTypeOptions,
            String answerText
    ) {
        return build(SYSTEM_PROMPT, EXPRESSION_VARIANTS_JSON, userErrorType.getLearningMode(),
                errorFocus(userErrorType, errorType), question, answers, errorTypeOptions, answerText);
    }

    /**
     * @param targetExpression 用户想掌握的整句说法，复习衍生题时也以它为准
     */
    public AiQuestionPrompt buildForExpression(
            UserErrorType userErrorType,
            String targetExpression,
            Question question,
            List<QuestionAnswer> answers,
            List<AiErrorTypeOptionDTO> errorTypeOptions,
            String answerText
    ) {
        return build(EXPRESSION_SYSTEM_PROMPT, "", userErrorType.getLearningMode(),
                expressionFocus(userErrorType, targetExpression), question, answers, errorTypeOptions, answerText);
    }

    private AiQuestionPrompt build(
            String systemPrompt,
            String extraJsonFields,
            String learningMode,
            Map<String, Object> reviewFocus,
            Question question,
            List<QuestionAnswer> answers,
            List<AiErrorTypeOptionDTO> errorTypeOptions,
            String answerText
    ) {
        String userPrompt = """
                请评估本次复习作答。

                复习重点：%s
                题目信息：%s
                参考答案：%s
                可选错误类型：%s
                用户答案：%s

                JSON结构：
                {"review":{"quality":0,"targetErrorResolved":false,"feedback":"中文反馈","scores":{"grammarVocabularyScore":0,"naturalFluencyScore":0,"scenarioAdaptationScore":0,"informationCompletenessScore":0},"errorAnalysis":[{"errorTypeCode":"可选code","original":"用户答案片段","issue":"中文说明","suggestion":"中文建议","severity":"MEDIUM","suggestedUserErrorTypeName":"不透露正确答案的具体复习重点","suggestedUserErrorTypeDescription":"先写不应该怎么说及原因，再写可以怎么说"}]%s}}
                """.formatted(
                toJson(reviewFocus),
                toJson(question),
                toJson(answers),
                toJson(errorTypeOptions),
                answerText.trim(),
                extraJsonFields
        );
        TranslationDirection direction = TranslationDirection.fromLearningMode(learningMode);
        return new AiQuestionPrompt(direction.applyPromptRules(systemPrompt), direction.applyPromptRules(userPrompt));
    }

    private Map<String, Object> errorFocus(UserErrorType userErrorType, ErrorType errorType) {
        return Map.of(
                "userErrorTypeName", userErrorType.getName(),
                "userErrorTypeDescription", userErrorType.getDescription(),
                "errorTypeCode", errorType.getCode(),
                "errorTypeName", errorType.getName());
    }

    private Map<String, Object> expressionFocus(UserErrorType userErrorType, String targetExpression) {
        Map<String, Object> focus = new LinkedHashMap<>();
        focus.put("name", userErrorType.getName());
        focus.put("targetExpression", targetExpression);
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
