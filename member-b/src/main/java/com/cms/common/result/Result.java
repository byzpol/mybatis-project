package com.cms.common.result;

import lombok.Data;

import java.io.Serializable;

/**
 * 统一返回体。
 *
 * <p>所有接口（成功或失败）都返回本结构，前端固定按 {@code code} 判断结果、
 * 取 {@code message} 提示、取 {@code data} 渲染。通过静态工厂方法构造，
 * 业务代码不直接 new。</p>
 *
 * @param <T> 业务数据类型
 */
@Data
public class Result<T> implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 状态码，见 {@link ResultCode} */
    private Integer code;

    /** 提示信息 */
    private String message;

    /** 业务数据 */
    private T data;

    /** 响应时间戳（毫秒） */
    private Long timestamp;

    public Result() {
        this.timestamp = System.currentTimeMillis();
    }

    /** 成功（无数据返回） */
    public static <T> Result<T> success() {
        return success(null);
    }

    /** 成功并携带数据 */
    public static <T> Result<T> success(T data) {
        Result<T> r = new Result<>();
        r.setCode(ResultCode.SUCCESS.getCode());
        r.setMessage(ResultCode.SUCCESS.getMessage());
        r.setData(data);
        return r;
    }

    /** 按状态码失败 */
    public static <T> Result<T> fail(ResultCode resultCode) {
        return fail(resultCode.getCode(), resultCode.getMessage());
    }

    /** 按状态码失败并自定义提示（如业务异常的具体信息） */
    public static <T> Result<T> fail(ResultCode resultCode, String message) {
        return fail(resultCode.getCode(), message);
    }

    /** 自定义码与提示 */
    public static <T> Result<T> fail(Integer code, String message) {
        Result<T> r = new Result<>();
        r.setCode(code);
        r.setMessage(message);
        return r;
    }
}
