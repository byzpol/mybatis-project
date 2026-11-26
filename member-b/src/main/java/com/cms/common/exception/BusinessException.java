package com.cms.common.exception;

import com.cms.common.result.ResultCode;
import lombok.Getter;

/**
 * 业务异常。
 *
 * <p>业务规则不满足时主动抛出（如层级非法、删除前占用校验未通过、
 * 审批状态不允许当前操作），由全局异常处理器统一转成标准返回体，
 * 不向前端暴露堆栈。</p>
 */
@Getter
public class BusinessException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** 错误码，默认业务失败 */
    private final Integer code;

    public BusinessException(String message) {
        super(message);
        this.code = ResultCode.BUSINESS_FAIL.getCode();
    }

    public BusinessException(ResultCode resultCode) {
        super(resultCode.getMessage());
        this.code = resultCode.getCode();
    }

    public BusinessException(ResultCode resultCode, String message) {
        super(message);
        this.code = resultCode.getCode();
    }
}
