package com.sazare.service.ai.validation;

import com.sazare.common.PolitenessLevel;
import com.sazare.dto.AiExpressionVariantsDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

class AiExpressionVariantsParserTest {

    private static final String ANSWER = "資料を見てもらえますか。";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @ParameterizedTest
    @ValueSource(strings = {
            "null", "[]", "\"文本\"", "{}",
            "{\"alternatives\":\"文本\",\"politenessLevels\":{}}",
            "{\"alternatives\":[null,1,{\"expression\":\"中文\",\"note\":\"说明\"},{\"expression\":\"お願いします\"}]}"
    })
    void malformedContentShouldBeDroppedWithoutException(String json) {
        assertThat(parse(json)).isNull();
    }

    @Test
    void alternativesShouldExcludeUserAnswerAndDuplicatesAndKeepAtMostThree() {
        AiExpressionVariantsDTO variants = parse("""
                {"answerNatural":"true","alternatives":[
                  {"expression":"資料を、見てもらえますか","note":"与答案相同"},
                  {"expression":"資料を見てくれますか。","note":"一"},
                  {"expression":"資料を見てくれますか","note":"重复"},
                  {"expression":"資料を確認してもらえますか。","note":"二"},
                  {"expression":"資料に目を通してもらえますか。","note":"三"},
                  {"expression":"資料をお願いできますか。","note":"四"}
                ]}
                """);

        assertThat(variants.answerNatural()).isFalse();
        assertThat(variants.alternatives()).extracting(AiExpressionVariantsDTO.Alternative::note)
                .containsExactly("一", "二", "三");
        assertThat(variants.politenessLevels()).isEmpty();
    }

    @Test
    void politenessLevelsShouldSkipQuestionLevelAndInvalidItemsAndKeepOrder() {
        AiExpressionVariantsDTO variants = parse("""
                {"answerNatural":true,"answerPoliteness":"UNKNOWN","questionPoliteness":"POLITE","questionAudience":"同事",
                 "politenessLevels":[
                  {"politeness":"FORMAL","expression":"資料をご覧いただけますか。","audience":"客户","contextText":"请客户看资料。"},
                  {"politeness":"POLITE","expression":"資料を見てください。","audience":"同事","contextText":"本题档位。"},
                  {"politeness":"CASUAL","expression":"資料見てくれる？","audience":"朋友","contextText":"请朋友看资料。"},
                  {"politeness":"CASUAL","expression":"資料見て。","audience":"朋友","contextText":"重复档位。"}
                ]}
                """);

        assertThat(variants.answerPoliteness()).isNull();
        assertThat(variants.politenessLevels()).extracting(AiExpressionVariantsDTO.PolitenessVariant::expression)
                .containsExactly("資料見てくれる？", "資料をご覧いただけますか。");
        assertThat(variants.politenessLevels()).extracting(AiExpressionVariantsDTO.PolitenessVariant::politeness)
                .containsExactly(PolitenessLevel.CASUAL, PolitenessLevel.FORMAL);
    }

    private AiExpressionVariantsDTO parse(String json) {
        return AiExpressionVariantsParser.parse(objectMapper.readTree(json), ANSWER);
    }
}
