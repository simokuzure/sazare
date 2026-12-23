package com.sazare.util;

import java.util.List;
import java.util.regex.Pattern;

public final class LanguageTextUtils {

    private static final Pattern CHINESE_PATTERN = Pattern.compile("[\\u4e00-\\u9fff]");
    private static final Pattern LATIN_PATTERN = Pattern.compile("\\p{IsLatin}");
    private static final Pattern JAPANESE_KANA_PATTERN = Pattern.compile("[\\u3040-\\u30ff]");
    private static final Pattern PARAGRAPH_SEPARATOR_PATTERN = Pattern.compile("\\n\\s*\\n");

    private static final Pattern NON_WORD_PATTERN = Pattern.compile("[\\p{P}\\p{S}\\s]");

    private LanguageTextUtils() {
    }

    public static boolean containsChinese(String value) {
        return value != null && CHINESE_PATTERN.matcher(value).find();
    }

    public static boolean containsLatin(String value) {
        return value != null && LATIN_PATTERN.matcher(value).find();
    }

    public static boolean containsJapaneseKana(String value) {
        return value != null && JAPANESE_KANA_PATTERN.matcher(value).find();
    }

    /**
     * 忽略标点、符号和空白后是否为同一说法。
     */
    public static boolean isSameExpression(String left, String right) {
        return left != null && right != null
                && NON_WORD_PATTERN.matcher(left).replaceAll("").equals(NON_WORD_PATTERN.matcher(right).replaceAll(""));
    }

    public static String normalizeLineBreaks(String text) {
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    /**
     * 统一换行并去掉首尾空白，用于题目原文与作答文本入库前的规范化。
     */
    public static String normalizeText(String text) {
        return normalizeLineBreaks(text).trim();
    }

    /**
     * 文章题以空行分隔句子段落，返回每段去除首尾空白后的文本。
     */
    public static List<String> splitParagraphs(String text) {
        return List.of(PARAGRAPH_SEPARATOR_PATTERN.split(normalizeLineBreaks(text)))
                .stream()
                .map(String::trim)
                .toList();
    }
}
