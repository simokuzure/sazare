package com.sazare.service.ai.prompt;

import com.sazare.common.ReviewFocusType;
import com.sazare.dto.AiErrorTypeOptionDTO;
import com.sazare.dto.AiQuestionTagOptionDTO;
import com.sazare.entity.ErrorType;
import com.sazare.entity.Question;
import com.sazare.entity.QuestionAnswer;
import com.sazare.entity.UserErrorType;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AiReviewPromptBuilderTest {

    @Test
    void scoringPromptShouldContainReviewFocusAndQualityContract() {
        var prompt = new AiReviewScoringPromptBuilder(new ObjectMapper()).build(
                userErrorType(), errorType(), question(), List.of(answer()),
                List.of(new AiErrorTypeOptionDTO(1L, "PARTICLE_CASE", "格助词", "说明", "PARTICLE", "助词")),
                "電車に間に合いました"
        );

        assertThat(prompt.systemPrompt()).contains("复习重点", "自然", "quality", "targetErrorResolved", "0到2", "0到100", "不得透露答案");
        assertThat(prompt.userPrompt()).contains(
                "赶上交通工具时误用を", "電車に間に合いました", "grammarVocabularyScore");
    }

    @Test
    void scoringPromptShouldFailAnswerThatAvoidsReviewFocusWithoutCallingItWrong() {
        var prompt = new AiReviewScoringPromptBuilder(new ObjectMapper()).build(
                userErrorType(), errorType(), question(), List.of(answer()), List.of(), "電車に乗れました");

        assertThat(prompt.systemPrompt())
                .contains("没有用到复习重点时，不算掌握，即使句子本身正确自然")
                .contains("考查语义、语气或词义的区分时", "必须先肯定它没有问题", "没有用到复习重点本身不是错误")
                .doesNotContain("自然且满足复习重点的等价表达可以接受");
    }

    @Test
    void scoringPromptShouldPassAvoidanceFocusWhenErrorIsNotRepeated() {
        var prompt = new AiReviewScoringPromptBuilder(new ObjectMapper()).build(
                userErrorType(), errorType(), question(), List.of(answer()), List.of(), "電車に間に合いました");

        assertThat(prompt.systemPrompt())
                .contains("“不用X”“避免X”", "没有再用X或犯同类错误，并准确表达了题目的意思，就算掌握")
                .contains("更贴切的说法写进feedback，不作为不通过的理由")
                .contains("名称只写“误用X”的不属于此类", "除“不用X”“避免X”这类复习重点外");
    }

    @Test
    void onlyErrorScoringPromptShouldRequestExpressionVariantsAfterPassing() {
        var builder = new AiReviewScoringPromptBuilder(new ObjectMapper());
        var errorPrompt = builder.build(
                userErrorType(), errorType(), question(), List.of(answer()), List.of(), "電車に間に合いました");
        var expressionPrompt = builder.build(
                expressionFocus("電車に乗れました"), null, question(), List.of(answer()), List.of(), "電車に間に合いました");

        assertThat(errorPrompt.systemPrompt())
                .contains("quality 为 0 到 2 时 expressionVariants 必须为 null", "都不得出现复习重点要纠正的错误");
        assertThat(errorPrompt.userPrompt()).contains("}],\"expressionVariants\":{");
        assertThat(expressionPrompt.systemPrompt()).doesNotContain("expressionVariants");
        assertThat(expressionPrompt.userPrompt()).doesNotContain("expressionVariants");
    }

    @Test
    void questionPromptShouldContainExistingQuestionsAndSingleQuestionContract() {
        var prompt = new AiReviewQuestionPromptBuilder(new ObjectMapper()).build(
                userErrorType(), errorType(), List.of(question()), List.of(), Map.of(10L, List.of(answer())),
                List.of(new AiQuestionTagOptionDTO("DAILY_TRAVEL", "日常出行", "日常交通出行场景")),
                List.of(new AiQuestionTagOptionDTO("FUNCTION_CONFIRM", "确认", "确认信息")));

        assertThat(prompt.systemPrompt())
                .contains("复习重点", "一道", "1到10个答案", "二级标签")
                .contains("contextText只能客观说明", "不得包含考查意图", "语法或词汇要求只写入grammarPoint")
                .contains("不得按源语言的表面结构逐词翻译")
                .contains("不得把“我/你”或“I/you”机械翻成「わたし」「あなた」")
                .contains("只有省略会造成歧义");
        assertThat(prompt.userPrompt()).contains(
                "请翻译", "電車に間に合いました", "DAILY_TRAVEL", "FUNCTION_CONFIRM", "tagCodes");
    }

    @Test
    void errorQuestionPromptShouldKeepErrorTriggerFromOriginalQuestionOnly() {
        Question derived = question();
        derived.setId(11L);
        derived.setSourceText("已有衍生题题干");
        var prompt = new AiReviewQuestionPromptBuilder(new ObjectMapper()).build(
                userErrorType(), errorType(), List.of(question()), List.of(derived),
                Map.of(10L, List.of(answer())), List.of(), List.of());

        assertThat(prompt.systemPrompt())
                .contains("错误卡片附加规则", "题干必须保留同类诱因", "REFERENCE答案可以变换其他部分，但同样不得绕开复习重点", "原题是判断诱因的唯一基准")
                .doesNotContain("表达卡片附加规则");
        String originalSection = prompt.userPrompt().substring(
                prompt.userPrompt().indexOf("原题及答案"), prompt.userPrompt().indexOf("已有衍生题及答案"));
        assertThat(originalSection).contains("请翻译").doesNotContain("已有衍生题题干");
        assertThat(prompt.userPrompt()).contains("已有衍生题题干")
                .doesNotContain("\"grammarPoint\" : \"に間に合う\"");
    }

    @Test
    void tagPromptShouldRequireReclassificationFromSentenceMeaning() {
        var prompt = new AiReviewTagPromptBuilder(new ObjectMapper()).build(
                question(),
                List.of(new AiQuestionTagOptionDTO("DAILY_TRAVEL", "日常出行", "日常交通出行场景")),
                List.of(new AiQuestionTagOptionDTO("FUNCTION_CONFIRM", "确认", "确认信息")));

        assertThat(prompt.systemPrompt()).contains("实际语义重新选择", "不得继承来源题标签", "不得使用文章体裁标签", "1个二级场景标签");
        assertThat(prompt.userPrompt()).contains("请翻译", "下面的复习句", "DAILY_TRAVEL", "FUNCTION_CONFIRM", "tagCodes")
                .doesNotContain("下面的文章复习句");
    }

    @Test
    void expressionScoringPromptShouldRejectOriginalExpressionWithoutErrorType() {
        var prompt = new AiReviewScoringPromptBuilder(new ObjectMapper()).build(
                expressionFocus("電車に乗れました"), null, question(), List.of(answer()), List.of(), "電車に乗れました");

        assertThat(prompt.systemPrompt())
                .contains("表达卡片", "originalExpression", "不算通过", "targetErrorResolved", "contextText");
        assertThat(prompt.userPrompt()).contains("\"originalExpression\" : \"電車に乗れました\"")
                .doesNotContain("\"errorTypeName\" :");
    }

    @Test
    void expressionQuestionPromptShouldKeepTargetExpressionAndPoliteness() {
        var prompt = new AiReviewQuestionPromptBuilder(new ObjectMapper()).buildForExpression(
                expressionFocus(null), List.of(question()), List.of(), Map.of(10L, List.of(answer())),
                List.of(new AiQuestionTagOptionDTO("DAILY_TRAVEL", "日常出行", "日常交通出行场景")), List.of());

        assertThat(prompt.systemPrompt()).contains("1到10个答案", "核心表达", "礼貌程度", "originalExpression")
                .doesNotContain("错误卡片附加规则");
        assertThat(prompt.userPrompt()).contains(
                "\"targetExpression\" : \"電車に間に合いました\"", "\"targetContext\" : \"日常交流\"");
    }

    private UserErrorType expressionFocus(String originalExpression) {
        UserErrorType type = new UserErrorType();
        type.setFocusType(ReviewFocusType.EXPRESSION);
        type.setName("赶上电车的说法");
        type.setOriginalExpression(originalExpression);
        return type;
    }

    private UserErrorType userErrorType() {
        UserErrorType type = new UserErrorType();
        type.setName("赶上交通工具时误用を");
        type.setDescription("表示赶上交通工具时应使用に。");
        return type;
    }

    private ErrorType errorType() {
        ErrorType type = new ErrorType();
        type.setCode("PARTICLE_CASE");
        type.setName("格助词");
        return type;
    }

    private Question question() {
        Question question = new Question();
        question.setId(10L);
        question.setQuestionType("TRANSLATION_ZH_TO_JA");
        question.setSourceText("请翻译");
        question.setContextText("日常交流");
        question.setLevel("N4");
        question.setDifficulty(2);
        question.setGrammarPoint("に間に合う");
        question.setSpoken(true);
        question.setBusiness(false);
        question.setExam(false);
        return question;
    }

    private QuestionAnswer answer() {
        QuestionAnswer answer = new QuestionAnswer();
        answer.setQuestionId(10L);
        answer.setAnswerText("電車に間に合いました");
        answer.setAnswerType("STANDARD");
        answer.setPrimaryAnswer(true);
        answer.setSortOrder(0);
        return answer;
    }
}
