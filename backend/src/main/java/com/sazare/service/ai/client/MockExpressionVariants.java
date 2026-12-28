package com.sazare.service.ai.client;

import java.util.List;
import java.util.Map;

final class MockExpressionVariants {

    private MockExpressionVariants() {
    }

    static Map<String, Object> create(String standardAnswer, boolean english) {
        return Map.of(
                "answerNatural", true,
                "answerPoliteness", "CASUAL",
                "questionPoliteness", "POLITE",
                "questionAudience", english ? "Coworkers, people you do not know well" : "同事、不太熟的人",
                "alternatives", List.of(
                        Map.of("expression", standardAnswer,
                                "note", english ? "The most common phrasing." : "最常见的说法。"),
                        Map.of("expression", "差し支えなければ、" + standardAnswer,
                                "note", english ? "Softer, leaves room to decline." : "语气更委婉，给对方留余地。")
                ),
                "politenessLevels", List.of(
                        Map.of("politeness", "CASUAL",
                                "expression", "ねえ、" + standardAnswer,
                                "audience", english ? "Friends, family" : "朋友、家人",
                                "contextText", english
                                        ? "You are chatting with a close friend after class."
                                        : "放学后和关系亲近的朋友聊天。"),
                        Map.of("politeness", "FORMAL",
                                "expression", "恐れ入りますが、" + standardAnswer,
                                "audience", english ? "Clients, superiors" : "客户、上级",
                                "contextText", english
                                        ? "You are speaking to an important client in a meeting."
                                        : "在会议上与重要客户说话。")
                )
        );
    }
}
