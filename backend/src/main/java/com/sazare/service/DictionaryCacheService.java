package com.sazare.service;

import com.sazare.dto.AiErrorTypeOptionDTO;
import com.sazare.entity.Tag;
import com.sazare.mapper.ErrorTypeMapper;
import com.sazare.mapper.TagMapper;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 进程内字典缓存。
 * 标签和错误类型只随 seed / 迁移脚本变化，变更后都会重启应用，因此不设置过期时间；
 * 云端单实例部署且频繁冷启动，没有必要为此引入 Redis。
 */
@Service
public class DictionaryCacheService {

    private static final Set<String> CACHEABLE_TAG_TYPES = Set.of("SCENE", "FUNCTION", "GENRE");

    private final TagMapper tagMapper;
    private final ErrorTypeMapper errorTypeMapper;
    private final Map<String, List<CachedTag>> tagsByType = new ConcurrentHashMap<>();
    private volatile List<AiErrorTypeOptionDTO> enabledLeafErrorTypes;

    public DictionaryCacheService(TagMapper tagMapper, ErrorTypeMapper errorTypeMapper) {
        this.tagMapper = tagMapper;
        this.errorTypeMapper = errorTypeMapper;
    }

    public List<AiErrorTypeOptionDTO> getEnabledLeafErrorTypes() {
        List<AiErrorTypeOptionDTO> cached = enabledLeafErrorTypes;
        if (cached != null) {
            return cached;
        }

        List<AiErrorTypeOptionDTO> errorTypes = immutable(errorTypeMapper.selectEnabledLeafOptions());
        enabledLeafErrorTypes = errorTypes;
        return errorTypes;
    }

    public List<Tag> getEnabledTagsByType(String tagType) {
        if (!CACHEABLE_TAG_TYPES.contains(tagType)) {
            return immutable(tagMapper.selectEnabledTagsByType(tagType));
        }

        List<CachedTag> cached = tagsByType.get(tagType);
        if (cached == null) {
            cached = immutable(tagMapper.selectEnabledTagsByType(tagType)).stream()
                    .map(CachedTag::from)
                    .toList();
            tagsByType.put(tagType, cached);
        }
        // Tag 是可变实体，每次返回新副本，避免调用方修改污染缓存。
        return cached.stream()
                .map(CachedTag::toTag)
                .toList();
    }

    private <T> List<T> immutable(List<T> values) {
        return values == null ? List.of() : List.copyOf(values);
    }

    private record CachedTag(
            Long id,
            String tagType,
            Long parentId,
            String code,
            String name,
            String description,
            String nameEn,
            String descriptionEn,
            Integer sortOrder,
            Boolean enabled,
            Boolean deleted
    ) {
        private static CachedTag from(Tag tag) {
            return new CachedTag(
                    tag.getId(), tag.getTagType(), tag.getParentId(), tag.getCode(), tag.getName(),
                    tag.getDescription(), tag.getNameEn(), tag.getDescriptionEn(), tag.getSortOrder(),
                    tag.getEnabled(), tag.getDeleted());
        }

        private Tag toTag() {
            Tag tag = new Tag();
            tag.setId(id);
            tag.setTagType(tagType);
            tag.setParentId(parentId);
            tag.setCode(code);
            tag.setName(name);
            tag.setDescription(description);
            tag.setNameEn(nameEn);
            tag.setDescriptionEn(descriptionEn);
            tag.setSortOrder(sortOrder);
            tag.setEnabled(enabled);
            tag.setDeleted(deleted);
            return tag;
        }
    }
}
