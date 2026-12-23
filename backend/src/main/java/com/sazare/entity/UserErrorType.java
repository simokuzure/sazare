package com.sazare.entity;

import com.sazare.common.ReviewFocusType;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
public class UserErrorType {

    private Long id;
    private Long userId;
    private ReviewFocusType focusType = ReviewFocusType.ERROR;
    /** 仅错误类有值。 */
    private Long errorTypeId;
    private String learningMode;
    private String name;
    private String description;
    /** 仅表达类使用：用户原来的说法。 */
    private String originalExpression;
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
