package com.sazare.common;

/**
 * 复习重点类型，决定复习卡片的评分标准和衍生题生成规则。
 */
public enum ReviewFocusType {

    /** 作答中出现的错误，目标是不再犯。 */
    ERROR,

    /** 用户希望掌握的说法，不对应系统错误类型，目标是能主动用出来。 */
    EXPRESSION
}
