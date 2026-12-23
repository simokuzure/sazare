package com.sazare.common;

/**
 * 日语礼貌程度，按从随意到郑重的顺序声明，展示时依赖该顺序。
 */
public enum PolitenessLevel {

    /** タメ口 */
    CASUAL,

    /** です・ます体 */
    POLITE,

    /** 敬语 */
    FORMAL
}
