package com.lab.cms.vo;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 分类审批留痕展示对象。
 *
 * <h3>为什么不直接把实体返给前端</h3>
 * <p>实体里的 {@code changeSnapshot} 是一整段分类 JSON（前后两份），
 * 列表页一行也用不到，10 条就是十几 KB 的无用载荷。
 * 把它挡在 VO 外面，列表接口的响应能小一个数量级。
 * 需要看快照时再去详情接口取（本工程暂未开放该接口，
 * 因为审批人点"通过/驳回"时并不需要读 JSON —— 快照是给审计回放用的）。
 *
 * <h3>为什么把 code 翻译成中文一起返回</h3>
 * <p>{@code changeType} 是 1~5 的整数，{@code auditResult} 是 0~2 的整数。
 * 让前端各写一份映射表，两边一旦不一致（比如这里加了 5=删除、前端还停在 4 种），
 * 页面就会出现"类型显示为空"。翻译在后端做一次，前端只负责展示。
 */
@Data
public class CategoryAuditLogVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 审批记录 ID（审批动作传的就是它） */
    private Long id;

    /** 分类 ID */
    private Long categoryId;

    /** 分类名称（联表带出，便于审批人知道"批的是哪个分类"） */
    private String categoryName;

    /** 变更类型：1新增 2编辑 3启用 4停用 5删除 */
    private Integer changeType;

    /** 变更类型中文，如"新增" */
    private String changeTypeDesc;

    /** 申请人 ID */
    private Long applicantId;

    /** 申请人姓名 */
    private String applicantName;

    /** 审批人 ID，未审批为 null */
    private Long approverId;

    /** 审批人姓名 */
    private String approverName;

    /** 审批结论：0待审批 1通过 2驳回 */
    private Integer auditResult;

    /** 审批结论中文，如"待审批" */
    private String auditResultDesc;

    /** 审批意见 */
    private String auditOpinion;

    /** 申请时间 */
    private LocalDateTime applyTime;

    /** 审批完成时间 */
    private LocalDateTime auditTime;
}
