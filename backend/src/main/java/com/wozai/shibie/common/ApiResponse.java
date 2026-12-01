package com.wozai.shibie.common;

/**
 * 统一返回结构：所有接口都返回它，HTTP 状态统一 200，业务成败看 code。
 * code = 0 表示成功，非 0 见 {@link ErrorCode}。
 */
public record ApiResponse<T>(int code, String message, T data, long timestamp) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(0, "ok", data, System.currentTimeMillis());
    }

    public static <T> ApiResponse<T> ok() {
        return ok(null);
    }

    public static <T> ApiResponse<T> fail(int code, String message) {
        return new ApiResponse<>(code, message, null, System.currentTimeMillis());
    }
}
