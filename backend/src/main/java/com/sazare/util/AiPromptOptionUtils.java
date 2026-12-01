package com.sazare.util;

import com.sazare.common.TranslationDirection;
import com.sazare.dto.AiErrorTypeOptionDTO;
import com.sazare.dto.AiQuestionTagOptionDTO;
import com.sazare.entity.Tag;

import java.util.List;

public final class AiPromptOptionUtils {

    private AiPromptOptionUtils() {
    }

    public static List<AiQuestionTagOptionDTO> toTagOptions(List<Tag> tags, TranslationDirection direction) {
        return tags.stream()
                .map(tag -> new AiQuestionTagOptionDTO(
                        tag.getCode(),
                        direction.displayText(tag.getName(), tag.getNameEn()),
                        direction.displayText(tag.getDescription(), tag.getDescriptionEn())))
                .toList();
    }

    public static List<AiErrorTypeOptionDTO> localizeErrorTypes(
            List<AiErrorTypeOptionDTO> options,
            TranslationDirection direction
    ) {
        return options.stream().map(option -> new AiErrorTypeOptionDTO(
                option.id(), option.code(),
                direction.displayText(option.name(), option.nameEn()),
                direction.displayText(option.description(), option.descriptionEn()),
                option.parentCode(),
                direction.displayText(option.parentName(), option.parentNameEn())
        )).toList();
    }
}
