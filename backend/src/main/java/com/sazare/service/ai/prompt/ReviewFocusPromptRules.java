package com.sazare.service.ai.prompt;

/**
 * 复习重点的共用命名规则。名称会在复习作答前显示，写出正确表达等于提前给出答案。
 */
final class ReviewFocusPromptRules {

    static final String NAMING = """
            复习重点名称会在复习作答前显示，不得透露答案：不能写出正确或推荐的日语表达，也不能写成“X与Y的区别”“应使用X”。
            名称用要表达的意思或场景加上考查点来写，例如“表示赶上交通工具时的助词选择”；需要引用日语时，只能引用用户写错的形式。正确用法只写在说明（description）中。
            """;

    private ReviewFocusPromptRules() {
    }
}
