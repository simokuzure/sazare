package com.sazare.service.ai.validation;

import com.sazare.common.PolitenessLevel;
import com.sazare.dto.AiExpressionVariantsDTO;
import com.sazare.dto.AiExpressionVariantsDTO.Alternative;
import com.sazare.dto.AiExpressionVariantsDTO.PolitenessVariant;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static com.sazare.util.LanguageTextUtils.containsJapaneseKana;
import static com.sazare.util.LanguageTextUtils.isSameExpression;

/**
 * 解析评分结果中的“换个说法”。它只是评分的附加内容，格式不合法的条目直接丢弃，
 * 不抛出异常，避免影响分数和错误分析。
 */
final class AiExpressionVariantsParser {

    private static final int MAX_ALTERNATIVES = 3;
    private static final int MAX_TEXT_LENGTH = 1000;

    private AiExpressionVariantsParser() {
    }

    /**
     * @return 没有任何可用说法时返回 null
     */
    static AiExpressionVariantsDTO parse(JsonNode node, String answerText) {
        if (node == null || !node.isObject()) {
            return null;
        }
        List<Alternative> alternatives = parseAlternatives(node.get("alternatives"), answerText);
        PolitenessLevel questionPoliteness = politeness(node, "questionPoliteness");
        List<PolitenessVariant> politenessLevels = questionPoliteness == null
                ? List.of()
                : parsePolitenessLevels(node.get("politenessLevels"), questionPoliteness);
        if (alternatives.isEmpty() && politenessLevels.isEmpty()) {
            return null;
        }
        JsonNode answerNatural = node.get("answerNatural");
        return new AiExpressionVariantsDTO(
                answerNatural != null && answerNatural.isBoolean() && answerNatural.booleanValue(),
                politeness(node, "answerPoliteness"), questionPoliteness, text(node, "questionAudience"),
                alternatives, politenessLevels);
    }

    private static List<Alternative> parseAlternatives(JsonNode nodes, String answerText) {
        List<Alternative> alternatives = new ArrayList<>();
        for (JsonNode node : elements(nodes)) {
            String expression = expression(node);
            String note = text(node, "note");
            if (expression == null || note == null || isSameExpression(expression, answerText)
                    || alternatives.stream().anyMatch(item -> isSameExpression(item.expression(), expression))) {
                continue;
            }
            alternatives.add(new Alternative(expression, note));
            if (alternatives.size() == MAX_ALTERNATIVES) {
                break;
            }
        }
        return List.copyOf(alternatives);
    }

    private static List<PolitenessVariant> parsePolitenessLevels(JsonNode nodes, PolitenessLevel questionPoliteness) {
        Map<PolitenessLevel, PolitenessVariant> variants = new EnumMap<>(PolitenessLevel.class);
        for (JsonNode node : elements(nodes)) {
            PolitenessLevel politeness = politeness(node, "politeness");
            String expression = expression(node);
            String audience = text(node, "audience");
            String contextText = text(node, "contextText");
            if (politeness != null && politeness != questionPoliteness
                    && expression != null && audience != null && contextText != null) {
                variants.putIfAbsent(politeness, new PolitenessVariant(politeness, expression, audience, contextText));
            }
        }
        return List.copyOf(variants.values());
    }

    private static List<JsonNode> elements(JsonNode node) {
        List<JsonNode> elements = new ArrayList<>();
        if (node != null && node.isArray()) {
            node.forEach(elements::add);
        }
        return elements;
    }

    private static String expression(JsonNode node) {
        String expression = text(node, "expression");
        return containsJapaneseKana(expression) ? expression : null;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual()) {
            return null;
        }
        String text = value.asString().trim();
        return text.isEmpty() || text.length() > MAX_TEXT_LENGTH ? null : text;
    }

    private static PolitenessLevel politeness(JsonNode node, String field) {
        String value = text(node, field);
        for (PolitenessLevel level : PolitenessLevel.values()) {
            if (level.name().equals(value)) {
                return level;
            }
        }
        return null;
    }
}
