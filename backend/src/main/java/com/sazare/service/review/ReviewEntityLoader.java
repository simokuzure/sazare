package com.sazare.service.review;

import com.sazare.common.ReviewFocusType;
import com.sazare.entity.ErrorType;
import com.sazare.entity.Question;
import com.sazare.entity.QuestionAnswer;
import com.sazare.entity.ReviewCard;
import com.sazare.entity.ReviewCycle;
import com.sazare.entity.User;
import com.sazare.entity.UserErrorType;
import com.sazare.exception.BusinessException;
import com.sazare.exception.ErrorCode;
import com.sazare.mapper.ErrorTypeMapper;
import com.sazare.mapper.QuestionAnswerMapper;
import com.sazare.mapper.QuestionMapper;
import com.sazare.mapper.ReviewCardMapper;
import com.sazare.mapper.ReviewCycleMapper;
import com.sazare.mapper.UserErrorTypeMapper;
import com.sazare.mapper.UserMapper;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 复习流程中"查询记录，不存在即报业务错误"的统一入口，保证各复习子流程的提示一致。
 */
@Component
public class ReviewEntityLoader {

    private static final String LOCAL_DEFAULT_USER_CODE = "LOCAL_DEFAULT";

    private final UserMapper userMapper;
    private final ReviewCardMapper reviewCardMapper;
    private final ReviewCycleMapper reviewCycleMapper;
    private final UserErrorTypeMapper userErrorTypeMapper;
    private final ErrorTypeMapper errorTypeMapper;
    private final QuestionMapper questionMapper;
    private final QuestionAnswerMapper questionAnswerMapper;

    public ReviewEntityLoader(
            UserMapper userMapper,
            ReviewCardMapper reviewCardMapper,
            ReviewCycleMapper reviewCycleMapper,
            UserErrorTypeMapper userErrorTypeMapper,
            ErrorTypeMapper errorTypeMapper,
            QuestionMapper questionMapper,
            QuestionAnswerMapper questionAnswerMapper
    ) {
        this.userMapper = userMapper;
        this.reviewCardMapper = reviewCardMapper;
        this.reviewCycleMapper = reviewCycleMapper;
        this.userErrorTypeMapper = userErrorTypeMapper;
        this.errorTypeMapper = errorTypeMapper;
        this.questionMapper = questionMapper;
        this.questionAnswerMapper = questionAnswerMapper;
    }

    public User requireLocalUser() {
        User user = userMapper.selectEnabledUserByCode(LOCAL_DEFAULT_USER_CODE);
        if (user == null) {
            throw business("默认用户不存在或未启用");
        }
        return user;
    }

    public ReviewCard requireCard(Long cardId, Long userId) {
        return requireCard(reviewCardMapper.selectByIdAndUserId(cardId, userId));
    }

    public ReviewCard requireCardForUpdate(Long cardId, Long userId) {
        return requireCard(reviewCardMapper.selectForUpdateByIdAndUserId(cardId, userId));
    }

    public ReviewCycle requireCurrentCycleForUpdate(Long cardId) {
        ReviewCycle cycle = reviewCycleMapper.selectCurrentForUpdateByCardId(cardId);
        if (cycle == null) {
            throw business("复习卡片没有进行中的周期");
        }
        return cycle;
    }

    public UserErrorType requireUserErrorType(ReviewCard card, Long userId) {
        UserErrorType type = userErrorTypeMapper.selectActiveByIdAndUserId(card.getUserErrorTypeId(), userId);
        if (type == null) {
            throw business("用户错误类型不存在或未启用");
        }
        return type;
    }

    /**
     * 表达类复习重点不对应系统错误类型，返回 null。
     */
    public ErrorType loadErrorType(UserErrorType userErrorType) {
        if (userErrorType.getFocusType() == ReviewFocusType.EXPRESSION) {
            return null;
        }
        ErrorType type = errorTypeMapper.selectEnabledLeafById(userErrorType.getErrorTypeId());
        if (type == null) {
            throw business("错误类型不存在或未启用");
        }
        return type;
    }

    public Question requireQuestion(Long questionId) {
        Question question = questionMapper.selectActiveQuestionById(questionId);
        if (question == null) {
            throw business("题目不存在或未启用");
        }
        return question;
    }

    public List<QuestionAnswer> requireAnswers(Long questionId) {
        List<QuestionAnswer> answers = questionAnswerMapper.selectActiveAnswersByQuestionId(questionId);
        if (answers.isEmpty()) {
            throw business("题目没有可用答案");
        }
        return answers;
    }

    private ReviewCard requireCard(ReviewCard card) {
        if (card == null) {
            throw business("复习卡片不存在或已删除");
        }
        return card;
    }

    private BusinessException business(String message) {
        return new BusinessException(ErrorCode.BUSINESS_ERROR, message);
    }
}
