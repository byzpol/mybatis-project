package com.lab.cms.dto;

import lombok.Data;

import javax.validation.constraints.NotNull;
import javax.validation.constraints.Size;
import java.io.Serializable;

/**
 * 审批入参。
 *
 * <h3>为什么 pass 用 Boolean 而不是 int 状态码</h3>
 * <p>审批只有"通过/驳回"两个出口，用布尔语义最直接；
 * 落库时再翻译成 {@code ApplyStatus.APPROVED / REJECTED}。
 * 若让前端直接传状态码，等于把状态机的入口暴露成任意值 ——
 * 前端传个 2 就能跳过"必须填意见"的校验。
 */
@Data
public class ApplyAuditDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** true=通过，false=驳回 */
    @NotNull(message = "审批结论不能为空")
    private Boolean pass;

    /** 审批意见（驳回时必填，通过时可选） */
    @Size(max = 500, message = "审批意见长度不能超过 500")
    private String opinion;
}
