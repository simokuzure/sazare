package com.sazare.service.ai.validation;

import com.sazare.dto.AiErrorTypeOptionDTO;
import com.sazare.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReviewAiResponseValidatorTest {

    private ReviewAiResponseValidator validator;
    private Map<String, AiErrorTypeOptionDTO> options;

    @BeforeEach
    void setUp() {
        validator = new ReviewAiResponseValidator(new ObjectMapper(), new AiErrorAnalysisValidator());
        options = Map.of("PARTICLE_CASE", new AiErrorTypeOptionDTO(
                1L, "PARTICLE_CASE", "格助词", "格助词误用", "PARTICLE", "助词"));
    }

    @Test
    void shouldParseValidScoringResponse() {
        var review = validator.parseScoring("""
                {"review":{"quality":4,"targetErrorResolved":true,"feedback":"目标错误已解决。","scores":{"grammarVocabularyScore":80,"naturalFluencyScore":81,"scenarioAdaptationScore":82,"informationCompletenessScore":83},"errorAnalysis":[]}}
                """, options, "電車に間に合いました");

        assertThat(review.quality()).isEqualTo(4);
        assertThat(review.targetErrorResolved()).isTrue();
    }

    @Test
    void shouldAcceptScoringFieldsInAnyOrder() {
        var review = validator.parseScoring("""
                {"review":{"feedback":"目标错误已解决。","errorAnalysis":[],"scores":{"informationCompletenessScore":83,"scenarioAdaptationScore":82,"naturalFluencyScore":81,"grammarVocabularyScore":80},"targetErrorResolved":true,"quality":4}}
                """, options, "電車に間に合いました");

        assertThat(review.quality()).isEqualTo(4);
        assertThat(review.feedback()).isEqualTo("目标错误已解决。");
    }

    @Test
    void shouldKeepExpressionVariantsOnlyWhenPassed() {
        String variants = """
                {"answerNatural":true,"answerPoliteness":"POLITE","questionPoliteness":"POLITE","questionAudience":"同事","alternatives":[{"expression":"なんとか電車に乗れました","note":"强调费了一番功夫才赶上。"}],"politenessLevels":[]}""";

        var passed = validator.parseScoring(scoring(3, true, variants), options, "電車に間に合いました");
        var failed = validator.parseScoring(scoring(2, false, variants), options, "電車に間に合いました");

        assertThat(passed.expressionVariants().alternatives()).extracting("expression")
                .containsExactly("なんとか電車に乗れました");
        assertThat(failed.expressionVariants()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "\"格式错误\"", "[]", "{\"alternatives\":[{\"expression\":1}]}"})
    void invalidExpressionVariantsShouldNotAffectScoring(String variants) {
        var review = validator.parseScoring(scoring(4, true, variants), options, "電車に間に合いました");

        assertThat(review.quality()).isEqualTo(4);
        assertThat(review.scores().naturalFluencyScore()).isEqualTo(81);
        assertThat(review.expressionVariants()).isNull();
    }

    private String scoring(int quality, boolean resolved, String variants) {
        return """
                {"review":{"quality":%d,"targetErrorResolved":%s,"feedback":"反馈。","scores":{"grammarVocabularyScore":80,"naturalFluencyScore":81,"scenarioAdaptationScore":82,"informationCompletenessScore":83},"errorAnalysis":[],"expressionVariants":%s}}
                """.formatted(quality, resolved, variants);
    }

    @Test
    void shouldRejectInconsistentQualityAndResolution() {
        assertThatThrownBy(() -> validator.parseScoring("""
                {"review":{"quality":2,"targetErrorResolved":true,"feedback":"仍有错误。","scores":{"grammarVocabularyScore":60,"naturalFluencyScore":60,"scenarioAdaptationScore":60,"informationCompletenessScore":60},"errorAnalysis":[]}}
                """, options, "電車を間に合いました"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不一致");
    }

    @Test
    void shouldRejectCandidateWhoseOriginalIsNotInAnswer() {
        assertThatThrownBy(() -> validator.parseScoring("""
                {"review":{"quality":3,"targetErrorResolved":true,"feedback":"目标错误已解决。","scores":{"grammarVocabularyScore":70,"naturalFluencyScore":70,"scenarioAdaptationScore":70,"informationCompletenessScore":70},"errorAnalysis":[{"errorTypeCode":"PARTICLE_CASE","original":"バスを","issue":"助词错误","suggestion":"使用に","severity":"MEDIUM","suggestedUserErrorTypeName":"赶上交通工具时误用を","suggestedUserErrorTypeDescription":"赶上交通工具时应使用に。"}]}}
                """, options, "電車に間に合いました"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不属于用户答案");
    }

    @Test
    void shouldRejectMissingOrOutOfRangeScores() {
        assertThatThrownBy(() -> validator.parseScoring("""
                {"review":{"quality":4,"targetErrorResolved":true,"feedback":"目标错误已解决。","errorAnalysis":[]}}
                """, options, "電車に間に合いました"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("字段不合法");

        assertThatThrownBy(() -> validator.parseScoring("""
                {"review":{"quality":4,"targetErrorResolved":true,"feedback":"目标错误已解决。","scores":{"grammarVocabularyScore":101,"naturalFluencyScore":81,"scenarioAdaptationScore":82,"informationCompletenessScore":83},"errorAnalysis":[]}}
                """, options, "電車に間に合いました"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("grammarVocabularyScore");

        assertThatThrownBy(() -> validator.parseScoring("""
                {"review":{"quality":4,"targetErrorResolved":true,"feedback":"目标错误已解决。","scores":{"grammarVocabularyScore":80,"naturalFluencyScore":81,"scenarioAdaptationScore":82,"informationCompletenessScore":83,"extraScore":90},"errorAnalysis":[]}}
                """, options, "電車に間に合いました"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("字段不合法");
    }

    @Test
    void shouldAcceptScoreBoundaries() {
        var review = validator.parseScoring("""
                {"review":{"quality":4,"targetErrorResolved":true,"feedback":"目标错误已解决。","scores":{"grammarVocabularyScore":0,"naturalFluencyScore":100,"scenarioAdaptationScore":0,"informationCompletenessScore":100},"errorAnalysis":[]}}
                """, options, "電車に間に合いました");

        assertThat(review.scores().grammarVocabularyScore()).isZero();
        assertThat(review.scores().naturalFluencyScore()).isEqualTo(100);
    }

    @Test
    void shouldRejectDuplicateQuestionOrInvalidAnswers() {
        String duplicate = """
                {"question":{"sourceText":"请翻译这句话","contextText":"日常交流","grammarPoint":"助词","tagCodes":["DAILY_TRAVEL"],"answers":[{"answerText":"この文を訳してください。","answerType":"STANDARD","primaryAnswer":true,"sortOrder":0}]}}
                """;
        assertThatThrownBy(() -> validator.parseQuestion(
                duplicate, Set.of("请翻译这句话"), Set.of("DAILY_TRAVEL"), Set.of("DAILY_TRAVEL")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("重复");

        String invalidAnswers = """
                {"question":{"sourceText":"请翻译另一句话","contextText":"日常交流","grammarPoint":"助词","tagCodes":["DAILY_TRAVEL"],"answers":[{"answerText":"答えです。","answerType":"OTHER","primaryAnswer":true,"sortOrder":0}]}}
                """;
        assertThatThrownBy(() -> validator.parseQuestion(
                invalidAnswers, Set.of(), Set.of("DAILY_TRAVEL"), Set.of("DAILY_TRAVEL")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("answerType");
    }

    @Test
    void shouldAcceptGeneratedQuestionFieldsInAnyOrder() {
        var question = validator.parseQuestion("""
                {"question":{"answers":[{"sortOrder":0,"primaryAnswer":true,"answerType":"STANDARD","answerText":"この文を訳してください。"}],"tagCodes":["DAILY_TRAVEL","FUNCTION_CONFIRM"],"grammarPoint":"助词","sourceText":"请翻译这句话","contextText":"日常交流"}}
                """, Set.of(), Set.of("DAILY_TRAVEL"), Set.of("DAILY_TRAVEL", "FUNCTION_CONFIRM"));

        assertThat(question.sourceText()).isEqualTo("请翻译这句话");
        assertThat(question.answers()).hasSize(1);
    }

    @Test
    void shouldParseTagClassificationAndRejectInvalidSceneCount() {
        List<String> tagCodes = validator.parseTagCodes(
                "{\"tagCodes\":[\"DAILY_TRAVEL\",\"FUNCTION_CONFIRM\"]}",
                Set.of("DAILY_TRAVEL"),
                Set.of("DAILY_TRAVEL", "FUNCTION_CONFIRM"));

        assertThat(tagCodes).containsExactly("DAILY_TRAVEL", "FUNCTION_CONFIRM");
        assertThatThrownBy(() -> validator.parseTagCodes(
                "{\"tagCodes\":[\"FUNCTION_CONFIRM\"]}",
                Set.of("DAILY_TRAVEL"),
                Set.of("DAILY_TRAVEL", "FUNCTION_CONFIRM")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("场景标签");
    }
}
