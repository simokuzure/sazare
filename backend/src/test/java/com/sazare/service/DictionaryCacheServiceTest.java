package com.sazare.service;

import com.sazare.dto.AiErrorTypeOptionDTO;
import com.sazare.entity.Tag;
import com.sazare.mapper.ErrorTypeMapper;
import com.sazare.mapper.TagMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DictionaryCacheServiceTest {

    private TagMapper tagMapper;
    private ErrorTypeMapper errorTypeMapper;
    private DictionaryCacheService dictionaryCacheService;

    @BeforeEach
    void setUp() {
        tagMapper = mock(TagMapper.class);
        errorTypeMapper = mock(ErrorTypeMapper.class);
        dictionaryCacheService = new DictionaryCacheService(tagMapper, errorTypeMapper);
    }

    @Test
    void shouldLoadErrorTypesFromDatabaseOnlyOnce() {
        List<AiErrorTypeOptionDTO> errorTypes = List.of(errorType("PARTICLE"));
        when(errorTypeMapper.selectEnabledLeafOptions()).thenReturn(errorTypes);

        List<AiErrorTypeOptionDTO> first = dictionaryCacheService.getEnabledLeafErrorTypes();
        List<AiErrorTypeOptionDTO> second = dictionaryCacheService.getEnabledLeafErrorTypes();

        assertThat(first).containsExactlyElementsOf(errorTypes);
        assertThat(second).containsExactlyElementsOf(errorTypes);
        verify(errorTypeMapper, times(1)).selectEnabledLeafOptions();
    }

    @Test
    void shouldCacheAnEmptyTagList() {
        when(tagMapper.selectEnabledTagsByType("SCENE")).thenReturn(List.of());

        assertThat(dictionaryCacheService.getEnabledTagsByType("SCENE")).isEmpty();
        assertThat(dictionaryCacheService.getEnabledTagsByType("SCENE")).isEmpty();

        verify(tagMapper, times(1)).selectEnabledTagsByType("SCENE");
    }

    @Test
    void shouldReadCachedTagsWithoutCallingTheMapperAgain() {
        when(tagMapper.selectEnabledTagsByType("FUNCTION")).thenReturn(List.of(functionTag()));

        dictionaryCacheService.getEnabledTagsByType("FUNCTION");
        List<Tag> cached = dictionaryCacheService.getEnabledTagsByType("FUNCTION");

        assertThat(cached).extracting(Tag::getCode).containsExactly("FUNCTION_REQUEST");
        assertThat(cached).extracting(Tag::getNameEn).containsExactly("Request");
        assertThat(cached).extracting(Tag::getDescriptionEn).containsExactly("Request tag");
        verify(tagMapper, times(1)).selectEnabledTagsByType("FUNCTION");
    }

    @Test
    void shouldNotLetCallersModifyCachedTags() {
        when(tagMapper.selectEnabledTagsByType("FUNCTION")).thenReturn(List.of(functionTag()));

        dictionaryCacheService.getEnabledTagsByType("FUNCTION").getFirst().setName("被修改");

        assertThat(dictionaryCacheService.getEnabledTagsByType("FUNCTION"))
                .extracting(Tag::getName)
                .containsExactly("请求");
    }

    @Test
    void shouldNotCacheNonDictionaryTagTypes() {
        when(tagMapper.selectEnabledTagsByType("OTHER")).thenReturn(List.of());

        dictionaryCacheService.getEnabledTagsByType("OTHER");
        dictionaryCacheService.getEnabledTagsByType("OTHER");

        verify(tagMapper, times(2)).selectEnabledTagsByType("OTHER");
    }

    private Tag functionTag() {
        Tag tag = new Tag();
        tag.setId(1L);
        tag.setTagType("FUNCTION");
        tag.setCode("FUNCTION_REQUEST");
        tag.setName("请求");
        tag.setDescription("请求功能标签");
        tag.setNameEn("Request");
        tag.setDescriptionEn("Request tag");
        return tag;
    }

    private AiErrorTypeOptionDTO errorType(String code) {
        return new AiErrorTypeOptionDTO(1L, code, "错误类型", "说明", "GRAMMAR", "语法");
    }
}
