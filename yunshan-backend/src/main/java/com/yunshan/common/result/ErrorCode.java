package com.yunshan.common.result;

/**
 * 全局错误码（唯一口径，禁止在业务代码里散写数字）。
 *
 * <p>规划：200 成功；400 参数；401 未认证；403 越权；404 不存在；500 服务端；600 业务规则拒绝。
 */
public enum ErrorCode {

    SUCCESS(200, "成功"),
    PARAM_ERROR(400, "参数错误"),
    UNAUTHORIZED(401, "未登录或登录已失效"),
    FORBIDDEN(403, "无权访问该资源"),
    NOT_FOUND(404, "资源不存在"),
    SERVER_ERROR(500, "服务器内部错误"),
    BUSINESS_ERROR(600, "业务处理失败");

    private final int code;
    private final String message;

    ErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }

    public int getCode() {
        return code;
    }

    public String getMessage() {
        return message;
    }
}
