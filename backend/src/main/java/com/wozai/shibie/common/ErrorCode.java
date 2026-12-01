package com.wozai.shibie.common;

public enum ErrorCode {

    OK(0, "ok"),
    BAD_REQUEST(400, "参数不合法"),
    NOT_FOUND(404, "资源不存在"),
    NOT_IMPLEMENTED(501, "功能未实现"),
    INTERNAL(500, "服务内部错误");

    private final int code;
    private final String message;

    ErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }

    public int code() {
        return code;
    }

    public String message() {
        return message;
    }
}
