package com.sazare.service.question;

import com.sazare.entity.Tag;
import com.sazare.exception.BusinessException;
import com.sazare.exception.ErrorCode;
import com.sazare.mapper.TagMapper;
import com.sazare.service.DictionaryCacheService;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

import static com.sazare.util.TagHierarchyUtils.secondLevelTags;

/**
 * 解析题目相关的标签 code：手工录题的标签、AI 出题的候选标签与文章体裁。
 */
@Service
public class QuestionTagService {

    private static final String TAG_TYPE_GENRE = "GENRE";

    private final TagMapper tagMapper;
    private final DictionaryCacheService dictionaryCacheService;

    public QuestionTagService(TagMapper tagMapper, DictionaryCacheService dictionaryCacheService) {
        this.tagMapper = tagMapper;
        this.dictionaryCacheService = dictionaryCacheService;
    }

    public List<Tag> loadQuestionTags(List<String> tagCodes) {
        List<String> normalizedCodes = normalizeCodes(tagCodes);
        if (normalizedCodes.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "tagCodes 不能为空");
        }

        Map<String, Tag> tagMap = toTagMap(tagMapper.selectEnabledTagsByAnyCodes(normalizedCodes));
        List<String> missingCodes = normalizedCodes.stream()
                .filter(code -> !tagMap.containsKey(code))
                .toList();
        if (!missingCodes.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "标签 code 不存在或未启用: " + missingCodes);
        }
        return normalizedCodes.stream()
                .map(tagMap::get)
                .toList();
    }

    public List<Tag> loadCandidateTags(String tagType, List<String> requestedCodes) {
        List<String> codes = normalizeCodes(requestedCodes);
        if (codes.isEmpty()) {
            return secondLevelTags(dictionaryCacheService.getEnabledTagsByType(tagType));
        }

        List<Tag> tags = secondLevelTags(tagMapper.selectEnabledTagsByCodes(tagType, codes));
        Set<String> foundCodes = tags.stream()
                .map(Tag::getCode)
                .collect(Collectors.toSet());
        List<String> missingCodes = codes.stream()
                .filter(code -> !foundCodes.contains(code))
                .toList();
        if (!missingCodes.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, tagType + " 标签 code 不存在或未启用: " + missingCodes);
        }
        return tags;
    }

    /**
     * 未指定体裁时随机选择一个启用的体裁，避免 AI 文章长期集中在同一体裁。
     */
    public Tag resolveArticleGenre(String genreTagCode) {
        if (genreTagCode == null) {
            List<Tag> genreTags = dictionaryCacheService.getEnabledTagsByType(TAG_TYPE_GENRE);
            if (genreTags.isEmpty()) {
                throw new BusinessException(ErrorCode.BUSINESS_ERROR, "没有可用文章体裁");
            }
            return genreTags.get(ThreadLocalRandom.current().nextInt(genreTags.size()));
        }
        List<Tag> genreTags = tagMapper.selectEnabledTagsByCodes(TAG_TYPE_GENRE, List.of(genreTagCode));
        if (genreTags.size() != 1) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "genreTagCode 不存在、未启用或不是 GENRE 标签");
        }
        return genreTags.getFirst();
    }

    public Map<String, Tag> toTagMap(List<Tag> tags) {
        return tags.stream()
                .collect(Collectors.toMap(Tag::getCode, tag -> tag, (left, right) -> left, LinkedHashMap::new));
    }

    private List<String> normalizeCodes(List<String> codes) {
        if (codes == null || codes.isEmpty()) {
            return List.of();
        }
        return codes.stream()
                .map(String::trim)
                .collect(Collectors.toCollection(LinkedHashSet::new))
                .stream()
                .toList();
    }
}
