package com.sazare.service.impl;

import com.sazare.dto.ReviewCardCreateRequest;
import com.sazare.dto.UserAnswerDetailRow;
import com.sazare.dto.UserAnswerErrorConfirmRequest;
import com.sazare.dto.UserAnswerListItemRow;
import com.sazare.dto.UserAnswerQueryRequest;
import com.sazare.dto.UserErrorTypeListItemRow;
import com.sazare.dto.UserErrorTypeQueryRequest;
import com.sazare.entity.User;
import com.sazare.entity.UserAnswer;
import com.sazare.exception.BusinessException;
import com.sazare.exception.ErrorCode;
import com.sazare.mapper.QuestionAnswerMapper;
import com.sazare.mapper.TagMapper;
import com.sazare.mapper.UserAnswerMapper;
import com.sazare.mapper.UserErrorTypeMapper;
import com.sazare.mapper.UserMapper;
import com.sazare.service.UserAnswerService;
import com.sazare.service.answer.CustomReviewCardService;
import com.sazare.service.answer.UserAnswerErrorConfirmationService;
import com.sazare.util.QuestionVOConverter;
import com.sazare.vo.AnswerScoresVO;
import com.sazare.vo.PageVO;
import com.sazare.vo.QuestionAnswerVO;
import com.sazare.vo.ReviewCardCreatedVO;
import com.sazare.vo.TagVO;
import com.sazare.vo.UserAnswerDetailVO;
import com.sazare.vo.UserAnswerErrorVO;
import com.sazare.vo.UserAnswerListItemVO;
import com.sazare.vo.UserErrorTypeVO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class UserAnswerServiceImpl implements UserAnswerService {

    private static final String LOCAL_DEFAULT_USER_CODE = "LOCAL_DEFAULT";
    private static final String ANSWER_STATUS_REVIEWED = "REVIEWED";

    private final UserMapper userMapper;
    private final UserAnswerMapper userAnswerMapper;
    private final TagMapper tagMapper;
    private final QuestionAnswerMapper questionAnswerMapper;
    private final UserErrorTypeMapper userErrorTypeMapper;
    private final UserAnswerErrorConfirmationService errorConfirmationService;
    private final CustomReviewCardService customReviewCardService;

    public UserAnswerServiceImpl(
            UserMapper userMapper,
            UserAnswerMapper userAnswerMapper,
            TagMapper tagMapper,
            QuestionAnswerMapper questionAnswerMapper,
            UserErrorTypeMapper userErrorTypeMapper,
            UserAnswerErrorConfirmationService errorConfirmationService,
            CustomReviewCardService customReviewCardService
    ) {
        this.userMapper = userMapper;
        this.userAnswerMapper = userAnswerMapper;
        this.tagMapper = tagMapper;
        this.questionAnswerMapper = questionAnswerMapper;
        this.userErrorTypeMapper = userErrorTypeMapper;
        this.errorConfirmationService = errorConfirmationService;
        this.customReviewCardService = customReviewCardService;
    }

    @Override
    public PageVO<UserAnswerListItemVO> listUserAnswers(UserAnswerQueryRequest request) {
        validateScoreRange(request);

        User user = getLocalDefaultUser();
        long total = userAnswerMapper.countUserAnswers(user.getId(), request);
        if (total == 0) {
            return new PageVO<>(List.of(), request.page(), request.size(), 0);
        }

        long offset = (long) (request.page() - 1) * request.size();
        List<UserAnswerListItemVO> items = userAnswerMapper.selectUserAnswerList(
                        user.getId(),
                        request,
                        request.size(),
                        offset
                )
                .stream()
                .map(this::toVO)
                .toList();
        return new PageVO<>(items, request.page(), request.size(), total);
    }

    @Override
    public UserAnswerDetailVO getUserAnswerDetail(Long id) {
        User user = getLocalDefaultUser();
        UserAnswerDetailRow row = userAnswerMapper.selectUserAnswerDetail(user.getId(), id);
        if (row == null) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "答题记录不存在或已删除");
        }

        List<TagVO> tags = row.getQuestionId() == null
                ? List.of()
                : tagMapper.selectEnabledTagsByQuestionId(row.getQuestionId()).stream()
                        .map(QuestionVOConverter::toTagVO)
                        .toList();
        List<QuestionAnswerVO> answers = row.getQuestionId() == null
                ? List.of()
                : questionAnswerMapper.selectActiveAnswersByQuestionId(row.getQuestionId()).stream()
                        .map(QuestionVOConverter::toAnswerVO)
                        .toList();
        return toDetailVO(row, tags, answers);
    }

    @Override
    @Transactional
    public List<UserAnswerErrorVO> confirmUserAnswerErrors(
            Long userAnswerId,
            UserAnswerErrorConfirmRequest request
    ) {
        User user = getLocalDefaultUser();
        UserAnswer userAnswer = requireReviewedAnswer(user, userAnswerId, "仅已评分的作答可以确认错误");
        return errorConfirmationService.confirm(user, userAnswer, request);
    }

    @Override
    @Transactional
    public ReviewCardCreatedVO createReviewCard(Long userAnswerId, ReviewCardCreateRequest request) {
        User user = getLocalDefaultUser();
        UserAnswer userAnswer = requireReviewedAnswer(user, userAnswerId, "仅已评分的作答可以添加复习卡片");
        return customReviewCardService.create(user, userAnswer, request);
    }

    @Override
    public PageVO<UserErrorTypeVO> listUserErrorTypes(UserErrorTypeQueryRequest request) {
        User user = getLocalDefaultUser();
        long total = userErrorTypeMapper.countUserErrorTypes(
                user.getId(), request.status(), request.learningMode());
        if (total == 0) {
            return new PageVO<>(List.of(), request.page(), request.size(), 0);
        }

        long offset = (long) (request.page() - 1) * request.size();
        List<UserErrorTypeVO> items = userErrorTypeMapper.selectUserErrorTypeList(
                        user.getId(),
                        request.status(),
                        request.learningMode(),
                        request.size(),
                        offset
                )
                .stream()
                .map(this::toUserErrorTypeVO)
                .toList();
        return new PageVO<>(items, request.page(), request.size(), total);
    }

    private UserAnswer requireReviewedAnswer(User user, Long userAnswerId, String notReviewedMessage) {
        UserAnswer userAnswer = userAnswerMapper.selectActiveUserAnswerById(user.getId(), userAnswerId);
        if (userAnswer == null) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "作答记录不存在");
        }
        if (!ANSWER_STATUS_REVIEWED.equals(userAnswer.getAnswerStatus())) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, notReviewedMessage);
        }
        return userAnswer;
    }

    private void validateScoreRange(UserAnswerQueryRequest request) {
        if (request.minTotalScore() != null
                && request.maxTotalScore() != null
                && request.minTotalScore().compareTo(request.maxTotalScore()) > 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "minTotalScore 不能大于 maxTotalScore");
        }
    }

    private User getLocalDefaultUser() {
        User user = userMapper.selectEnabledUserByCode(LOCAL_DEFAULT_USER_CODE);
        if (user == null) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "本地用户不存在或不可用");
        }
        return user;
    }

    private UserAnswerListItemVO toVO(UserAnswerListItemRow row) {
        return new UserAnswerListItemVO(
                row.getId(),
                row.getQuestionId(),
                row.getLearningMode(),
                row.getQuestionType(),
                row.getSourceText(),
                row.getLevel(),
                row.getDifficulty(),
                row.getAnswerText(),
                row.getAnswerStatus(),
                new AnswerScoresVO(
                        row.getGrammarVocabularyScore(),
                        row.getNaturalFluencyScore(),
                        row.getScenarioAdaptationScore(),
                        row.getInformationCompletenessScore()
                ),
                row.getTotalScore(),
                row.getRevisedText(),
                row.getCreatedAt(),
                row.getUpdatedAt()
        );
    }

    private UserAnswerDetailVO toDetailVO(
            UserAnswerDetailRow row,
            List<TagVO> tags,
            List<QuestionAnswerVO> answers
    ) {
        return new UserAnswerDetailVO(
                row.getId(),
                row.getQuestionId(),
                row.getLearningMode(),
                row.getQuestionType(),
                row.getSourceText(),
                row.getContextText(),
                row.getLevel(),
                row.getDifficulty(),
                row.getGrammarPoint(),
                tags,
                answers,
                row.getAnswerText(),
                row.getAnswerStatus(),
                new AnswerScoresVO(
                        row.getGrammarVocabularyScore(),
                        row.getNaturalFluencyScore(),
                        row.getScenarioAdaptationScore(),
                        row.getInformationCompletenessScore()
                ),
                row.getTotalScore(),
                row.getOverallComment(),
                row.getRevisedText(),
                row.getCreatedAt(),
                row.getUpdatedAt()
        );
    }

    private UserErrorTypeVO toUserErrorTypeVO(UserErrorTypeListItemRow row) {
        return new UserErrorTypeVO(
                row.getId(),
                row.getLearningMode(),
                row.getErrorTypeId(),
                row.getErrorTypeCode(),
                row.getErrorTypeName(),
                row.getName(),
                row.getDescription(),
                row.getStatus(),
                row.getCreatedAt(),
                row.getUpdatedAt()
        );
    }
}
