package com.sazare.service.answer;

import com.sazare.entity.Question;
import com.sazare.entity.QuestionAnswer;
import com.sazare.entity.Tag;
import com.sazare.event.ReviewQuestionTagEnrichmentRequestedEvent;
import com.sazare.mapper.QuestionAnswerMapper;
import com.sazare.mapper.QuestionMapper;
import com.sazare.mapper.QuestionTagMapper;
import com.sazare.mapper.TagMapper;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 保存由作答错误派生出的复习题（单一主标准答案）。
 * 能沿用原题标签时直接复制；否则发布事件，由 AI 在事务提交后补全标签。
 */
@Component
public class PracticeReviewQuestionWriter {

    private static final String SOURCE_TYPE_REVIEW_DERIVED = "REVIEW_DERIVED";
    private static final String ANSWER_TYPE_STANDARD = "STANDARD";

    private final QuestionMapper questionMapper;
    private final QuestionAnswerMapper questionAnswerMapper;
    private final TagMapper tagMapper;
    private final QuestionTagMapper questionTagMapper;
    private final ApplicationEventPublisher eventPublisher;

    public PracticeReviewQuestionWriter(
            QuestionMapper questionMapper,
            QuestionAnswerMapper questionAnswerMapper,
            TagMapper tagMapper,
            QuestionTagMapper questionTagMapper,
            ApplicationEventPublisher eventPublisher
    ) {
        this.questionMapper = questionMapper;
        this.questionAnswerMapper = questionAnswerMapper;
        this.tagMapper = tagMapper;
        this.questionTagMapper = questionTagMapper;
        this.eventPublisher = eventPublisher;
    }

    /**
     * @param question     已填好题干内容的复习题，来源、状态与时间字段由本方法统一设置
     * @param tagSource    需要复制标签的原题；为 null 时改为请求 AI 补全标签
     * @return 新题目 id
     */
    public Long save(Question question, String referenceText, Question tagSource, LocalDateTime now) {
        question.setSourceType(SOURCE_TYPE_REVIEW_DERIVED);
        question.setEnabled(true);
        question.setDeleted(false);
        question.setCreatedAt(now);
        question.setUpdatedAt(now);
        questionMapper.insertQuestion(question);
        if (tagSource != null) {
            copyEnabledQuestionTags(tagSource, question.getId());
        }

        QuestionAnswer answer = new QuestionAnswer();
        answer.setQuestionId(question.getId());
        answer.setAnswerText(referenceText);
        answer.setAnswerType(ANSWER_TYPE_STANDARD);
        answer.setPrimaryAnswer(true);
        answer.setSortOrder(0);
        answer.setDeleted(false);
        answer.setCreatedAt(now);
        answer.setUpdatedAt(now);
        questionAnswerMapper.insertQuestionAnswer(answer);
        if (tagSource == null) {
            eventPublisher.publishEvent(new ReviewQuestionTagEnrichmentRequestedEvent(question.getId()));
        }
        return question.getId();
    }

    private void copyEnabledQuestionTags(Question sourceQuestion, Long targetQuestionId) {
        for (Tag tag : tagMapper.selectEnabledTagsByQuestionId(sourceQuestion.getId())) {
            questionTagMapper.insertQuestionTag(targetQuestionId, tag.getId());
        }
    }
}
