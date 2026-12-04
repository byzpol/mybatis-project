package com.cms.common.result;

import lombok.Getter;

/**
 * 统一状态码枚举。
 *
 * <p>前三位沿用 HTTP 语义，便于 RESTful 对接；1000 段为业务自定义码。
 * 全组共用同一套状态码，禁止各模块自行定义数字，避免前端无法统一处理。</p>
 */
@Getter
public enum ResultCode {

    SUCCESS(200, "操作成功"),
    PARAM_ERROR(400, "参数校验失败"),
    UNAUTHORIZED(401, "未登录或登录已过期"),
    FORBIDDEN(403, "没有操作权限"),
    NOT_FOUND(404, "资源不存在"),
    BUSINESS_FAIL(1000, "业务处理失败"),
    ERROR(500, "系统繁忙，请稍后再试");

    /** 状态码 */
    private final Integer code;

    /** 提示信息 */
    private final String message;

    ResultCode(Integer code, String message) {
        this.code = code;
        this.message = message;
    }
}
