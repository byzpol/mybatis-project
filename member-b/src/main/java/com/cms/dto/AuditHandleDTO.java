package com.cms.dto;

import lombok.Data;

import javax.validation.constraints.NotNull;
import javax.validation.constraints.Size;
import java.io.Serializable;

/**
 * 审批处理请求 DTO（通过/驳回）。
 *
 * <p>驳回时审批意见建议必填，由业务层校验；通过时意见可填可不填。</p>
 */
@Data
public class AuditHandleDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 审批记录ID */
    @NotNull(message = "审批记录ID不能为空")
    private Long logId;

    /** 审批意见 */
    @Size(max = 500, message = "审批意见长度不能超过500")
    private String opinion;
}
