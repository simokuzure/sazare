package com.sazare.util;

import com.sazare.dto.QuestionTagRow;
import com.sazare.entity.Question;
import com.sazare.entity.QuestionAnswer;
import com.sazare.entity.Tag;
import com.sazare.vo.QuestionAnswerVO;
import com.sazare.vo.QuestionVO;
import com.sazare.vo.TagVO;

import java.util.List;

public final class QuestionVOConverter {

    private QuestionVOConverter() {
    }

    public static QuestionVO toQuestionVO(Question question, List<Tag> tags, List<QuestionAnswer> answers) {
        return buildQuestionVO(question, tags.stream().map(QuestionVOConverter::toTagVO).toList(), answers);
    }

    public static QuestionVO toQuestionVOFromRows(
            Question question,
            List<QuestionTagRow> tags,
            List<QuestionAnswer> answers
    ) {
        return buildQuestionVO(question, tags.stream().map(QuestionVOConverter::toTagVO).toList(), answers);
    }

    private static QuestionVO buildQuestionVO(Question question, List<TagVO> tags, List<QuestionAnswer> answers) {
        return new QuestionVO(
                question.getId(),
                question.getQuestionType(),
                question.getSourceText(),
                question.getContextText(),
                question.getLevel(),
                question.getDifficulty(),
                question.getGrammarPoint(),
                question.getSpoken(),
                question.getBusiness(),
                question.getExam(),
                question.getSourceType(),
                question.getEnabled(),
                tags,
                answers.stream().map(QuestionVOConverter::toAnswerVO).toList(),
                question.getCreatedAt(),
                question.getUpdatedAt()
        );
    }

    public static TagVO toTagVO(Tag tag) {
        return new TagVO(
                tag.getId(),
                tag.getTagType(),
                tag.getParentId(),
                tag.getCode(),
                tag.getName(),
                tag.getDescription(),
                tag.getNameEn(),
                tag.getDescriptionEn(),
                tag.getSortOrder()
        );
    }

    public static TagVO toTagVO(QuestionTagRow tag) {
        return new TagVO(
                tag.getId(),
                tag.getTagType(),
                tag.getParentId(),
                tag.getCode(),
                tag.getName(),
                tag.getDescription(),
                tag.getNameEn(),
                tag.getDescriptionEn(),
                tag.getSortOrder()
        );
    }

    public static QuestionAnswerVO toAnswerVO(QuestionAnswer answer) {
        return new QuestionAnswerVO(
                answer.getId(),
                answer.getAnswerText(),
                answer.getAnswerType(),
                answer.getPrimaryAnswer(),
                answer.getSortOrder()
        );
    }
}
