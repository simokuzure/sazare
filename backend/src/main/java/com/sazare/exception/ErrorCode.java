package com.sazare.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum ErrorCode {

    PARAM_ERROR(40001, "参数错误"),
    BUSINESS_ERROR(40002, "业务处理失败"),
    UNAUTHORIZED(40100, "登录已失效，请刷新页面重新登录"),
    SYSTEM_ERROR(50000, "系统异常");

    private final int code;
    private final String message;
}

