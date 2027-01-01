package com.sazare.service.ai.prompt;

/**
 * 复习重点名称与说明的共用规则。名称会在复习作答前显示，写出正确表达等于提前给出答案。
 */
final class ReviewFocusPromptRules {

    static final String NAMING = """
            复习重点名称会在复习作答前显示，不得透露答案：不能写出正确或推荐的日语表达，也不能写成“X与Y的区别”“应使用X”。
            名称用要表达的意思或场景加上考查点来写，例如“表示赶上交通工具时的助词选择”；需要引用日语时，只能引用用户写错的形式。正确用法只写在说明（description）中。
            """;

    /** 错误卡片练习的是不再犯错，说明不能把某一种正确说法写成唯一答案。 */
    static final String ERROR_DESCRIPTION = """
            错误的说明（description）先写什么情形下不应该怎么说以及原因，再用“可以说”举出正确说法。正确说法通常不止一种，不得写成“应使用X”“必须用X”。
            例如“表示赶上交通工具时，不应该说「電車を間に合う」，因为「間に合う」的对象不用「を」表示；可以说「電車に間に合う」”。
            """;

    /** 评分和生成衍生题必须按同一标准确定要练习的说法，否则照参考答案作答也可能不通过。 */
    static final String CORE_EXPRESSION = """
            先确定核心表达：targetExpression是用户想掌握的整句目标说法，originalExpression是用户原来的说法（可能为null）。
            核心表达是targetExpression中区别于原来说法、值得迁移到其他场合的词语或句型，不包括人名、物品等具体内容。name指明了要练习的意思时，取targetExpression中对应的那一处；name没有指明时，取相对原来说法改动最关键的一处。
            """;

    private ReviewFocusPromptRules() {
    }
}
