package com.sazare.mapper;

import com.sazare.dto.QuestionQueryRequest;
import com.sazare.dto.UserAnswerListItemRow;
import com.sazare.dto.UserAnswerQueryRequest;
import com.sazare.service.ai.client.AiProviderHttpClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "spring.datasource.url=${CHAT_IMPORT_TEST_DB_URL}",
        "spring.datasource.username=${CHAT_IMPORT_TEST_DB_USER}",
        "spring.datasource.password=${CHAT_IMPORT_TEST_DB_PASSWORD}",
        "ai.provider=mock"
})
@EnabledIfEnvironmentVariable(named = "CHAT_IMPORT_TEST_DB_URL", matches = ".+")
@Transactional
class KeywordSearchDatabaseTest {

    @MockitoBean
    private AiProviderHttpClient aiHttpClient;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private QuestionMapper questionMapper;
    @Autowired private UserAnswerMapper userAnswerMapper;

    @Test
    void questionsMatchSourceTextOrActiveAnswerOnce() {
        Long bySource = question("検索テスト甲 Coffee 很好喝");
        Long byAnswer = question("另一道题");
        answer(byAnswer, "検索テスト甲を飲む", false);
        answer(byAnswer, "検索テスト甲をいただく", false);
        Long byDeletedAnswer = question("答案已删除的题");
        answer(byDeletedAnswer, "検索テスト甲", true);

        assertThat(questionIds("検索テスト甲")).containsExactlyInAnyOrder(bySource, byAnswer);
        assertThat(questionMapper.countQuestions(questionRequest("検索テスト甲"))).isEqualTo(2);
        assertThat(questionIds("検索テスト甲 COFFEE")).containsExactly(bySource);
    }

    @Test
    void wildcardCharactersAreMatchedLiterally() {
        Long percent = question("検索テスト乙100%完成");
        question("検索テスト乙100分完成");

        assertThat(questionIds("検索テスト乙100%")).containsExactly(percent);
        assertThat(questionIds("検索テスト乙100_")).isEmpty();
    }

    @Test
    void userAnswersMatchSourceTextOrOwnTextIncludingCorrections() {
        Long questionId = question("検索テスト丙的题目");
        Long bySource = userAnswer(questionId, "関係のない回答");
        Long byText = userAnswer(question("别的题目"), "検索テスト丙と書いた");
        Long correction = userAnswer(null, "検索テスト丙の添削");
        userAnswer(null, "別の添削");

        UserAnswerQueryRequest request = new UserAnswerQueryRequest(
                null, null, null, null, null, null, null, null, null, "検索テスト丙");
        assertThat(userAnswerMapper.selectUserAnswerList(userId(), request, 20, 0))
                .extracting(UserAnswerListItemRow::getId)
                .containsExactlyInAnyOrder(bySource, byText, correction);
        assertThat(userAnswerMapper.countUserAnswers(userId(), request)).isEqualTo(3);
    }

    private List<Long> questionIds(String keyword) {
        return questionMapper.selectQuestionIds(questionRequest(keyword), 20, 0);
    }

    private QuestionQueryRequest questionRequest(String keyword) {
        return new QuestionQueryRequest(
                "ZH_TO_JA", null, null, null, null, null, null, null, null, null, 1, 20, null, keyword);
    }

    private Long userId() {
        return jdbc.queryForObject("select id from users where user_code='LOCAL_DEFAULT'", Long.class);
    }

    private Long question(String sourceText) {
        return jdbc.queryForObject(
                "insert into questions(source_text) values(?) returning id", Long.class, sourceText);
    }

    private void answer(Long questionId, String answerText, boolean deleted) {
        jdbc.update("insert into question_answers(question_id,answer_text,deleted) values(?,?,?)",
                questionId, answerText, deleted);
    }

    private Long userAnswer(Long questionId, String answerText) {
        return jdbc.queryForObject(
                """
                insert into user_answers(user_id,question_id,answer_text,ai_revised_text)
                values(?,?,?,?) returning id
                """, Long.class, userId(), questionId, answerText, questionId == null ? "添削済み" : null);
    }
}
