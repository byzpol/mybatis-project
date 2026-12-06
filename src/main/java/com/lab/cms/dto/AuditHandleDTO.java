package com.lab.cms.dto;

import lombok.Data;

import javax.validation.constraints.NotNull;
import javax.validation.constraints.Size;
import java.io.Serializable;

/**
 * 审批处理请求 DTO（通过 / 驳回共用）。
 *
 * <p>来源：B 的 {@code com.cms.dto.AuditHandleDTO}，迁包而来。
 *
 * <h3>⚠️ 定位的是 {@code logId} 而不是 {@code categoryId}</h3>
 * <p>这一点最容易想错。审批的对象是"<b>那一条申请</b>"，不是"那个分类"：
 * 同一个分类可能先被申请改名、又被申请停用，两条申请同时在待审批列表里。
 * 若按 {@code categoryId} 审批，就无法表达"我批的是哪一条"，
 * 会出现"批了改名却把停用也一起批了"。
 *
 * <p>而且 {@code cms_category_audit_log.id} 是唯一的，用它做幂等判断
 * （{@code mustGetPending} 里查状态是不是 0）最直接。
 */
@Data
public class AuditHandleDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 审批记录 ID（{@code cms_category_audit_log.id}） */
    @NotNull(message = "审批记录ID不能为空")
    private Long logId;

    /**
     * 审批意见。
     * <p>通过时可为空；<b>驳回时必填</b> —— 该规则依赖"批还是驳"，
     * 因此不在本字段上用注解校验，而在 Service 层显式判断
     * （{@code CategoryAuditServiceImpl#reject}）。
     * <p>库里是 {@code VARCHAR(500)}，这里用 {@code @Size} 提前挡住超长，
     * 免得走到 MySQL 严格模式才报 1406。
     */
    @Size(max = 500, message = "审批意见长度不能超过500")
    private String opinion;
}
