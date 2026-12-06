package com.lab.cms.vo;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

/**
 * 工单详情视图对象 = 工单本身 + 审批时间线。
 *
 * <p>时间线是"留痕"的对外呈现：提交 → 领取 → 通过/驳回 → 生效，
 * 每一步谁做的、什么时候、说了什么，一条不少。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class ApplyDetailVO extends ApplyVO {

    private static final long serialVersionUID = 1L;

    /** 审批时间线（按时间升序） */
    private List<ApplyLogVO> timeline;

    /** 当前登录用户能否审批这张工单（前端据此显示/隐藏审批按钮） */
    private Boolean canAudit;

    /** 不能审批的原因（前端 tooltip 用） */
    private String cannotAuditReason;
}
