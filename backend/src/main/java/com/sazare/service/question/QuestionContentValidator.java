package com.sazare.service.question;

import com.sazare.common.TranslationDirection;
import com.sazare.dto.AiQuestionAnswerDTO;
import com.sazare.entity.Tag;
import com.sazare.exception.BusinessException;
import com.sazare.exception.ErrorCode;
import com.sazare.service.ai.validation.AiQuestionGenerationResponseValidator;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import static com.sazare.util.LanguageTextUtils.containsChinese;
import static com.sazare.util.LanguageTextUtils.containsJapaneseKana;
import static com.sazare.util.LanguageTextUtils.containsLatin;
import static com.sazare.util.LanguageTextUtils.normalizeText;
import static com.sazare.util.LanguageTextUtils.splitParagraphs;

/**
 * 手工新增 / 编辑题目时的业务内容校验：原文语言、标签组合、标准答案与文章段落对齐。
 */
@Component
public class QuestionContentValidator {

    private static final String TAG_TYPE_SCENE = "SCENE";
    private static final String TAG_TYPE_GENRE = "GENRE";
    private static final String ANSWER_TYPE_STANDARD = "STANDARD";
    private static final Pattern CHINESE_ARTICLE_END_PATTERN = Pattern.compile(".*[。？！][\"'”’」』》】）〕〗〙〛〉)]*$");
    private static final Pattern ENGLISH_ARTICLE_END_PATTERN = Pattern.compile(".*[.!?][\"'”’)]*$");
    private static final int ARTICLE_MAX_SENTENCES = 30;

    private final AiQuestionGenerationResponseValidator generationResponseValidator;

    public QuestionContentValidator(AiQuestionGenerationResponseValidator generationResponseValidator) {
        this.generationResponseValidator = generationResponseValidator;
    }

    public void validateSourceText(String questionType, String sourceText) {
        TranslationDirection direction = TranslationDirection.fromQuestionType(questionType);
        if (direction == TranslationDirection.ZH_TO_JA) {
            if (!containsChinese(sourceText)) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "sourceText 必须包含中文");
            }
            return;
        }
        if (!containsLatin(sourceText) || containsChinese(sourceText)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "sourceText 必须包含英文且不能包含中文");
        }
    }

    public void validateSelectedTags(String questionType, List<Tag> tags) {
        if (TranslationDirection.fromQuestionType(questionType).isArticle(questionType)) {
            long genreTagCount = tags.stream()
                    .filter(tag -> TAG_TYPE_GENRE.equals(tag.getTagType()))
                    .count();
            if (genreTagCount != 1) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "文章题必须且只能选择 1 个体裁标签");
            }
            return;
        }
        boolean hasSceneTag = tags.stream()
                .anyMatch(tag -> TAG_TYPE_SCENE.equals(tag.getTagType()));
        if (!hasSceneTag) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "tagCodes 至少需要 1 个场景标签");
        }
    }

    public void validateAnswers(String questionType, String sourceText, List<AiQuestionAnswerDTO> answers) {
        generationResponseValidator.validateAnswers(answers, "题目");
        TranslationDirection direction = TranslationDirection.fromQuestionType(questionType);
        if (direction.isArticle(questionType)) {
            validateArticleContent(direction, sourceText, answers);
        }
    }

    private void validateArticleContent(
            TranslationDirection direction,
            String sourceText,
            List<AiQuestionAnswerDTO> answers
    ) {
        if (answers.size() != 1
                || !ANSWER_TYPE_STANDARD.equals(answers.getFirst().answerType())
                || !Boolean.TRUE.equals(answers.getFirst().primaryAnswer())) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "文章题必须有且只有 1 个主标准答案");
        }
        List<String> sourceSegments = splitArticleSegments(sourceText, "sourceText");
        List<String> referenceSegments = splitArticleSegments(answers.getFirst().answerText(), "answerText");
        if (sourceSegments.size() != referenceSegments.size()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "文章题原文与日文参考答案段落数必须一致");
        }
        for (String sourceSegment : sourceSegments) {
            validateArticleSourceSegment(direction, sourceSegment);
        }
        Set<String> uniqueReferences = new LinkedHashSet<>();
        for (String referenceSegment : referenceSegments) {
            if (!containsJapaneseKana(referenceSegment)) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "文章题每个 answerText 段落必须包含日语假名");
            }
            if (!uniqueReferences.add(referenceSegment)) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "文章题日文参考句不能重复");
            }
        }
    }

    private void validateArticleSourceSegment(TranslationDirection direction, String sourceSegment) {
        if (direction == TranslationDirection.ZH_TO_JA) {
            if (!containsChinese(sourceSegment)
                    || !CHINESE_ARTICLE_END_PATTERN.matcher(sourceSegment).matches()) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "文章题每个 sourceText 段落必须是完整中文句子");
            }
            return;
        }
        if (!containsLatin(sourceSegment)
                || containsChinese(sourceSegment)
                || !ENGLISH_ARTICLE_END_PATTERN.matcher(sourceSegment).matches()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "文章题每个 sourceText 段落必须是不含中文的完整英文句子");
        }
    }

    private List<String> splitArticleSegments(String text, String fieldName) {
        List<String> segments = splitParagraphs(normalizeText(text));
        if (segments.isEmpty() || segments.size() > ARTICLE_MAX_SENTENCES
                || segments.stream().anyMatch(String::isBlank)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, fieldName + " 文章段落不合法");
        }
        return segments;
    }
}
