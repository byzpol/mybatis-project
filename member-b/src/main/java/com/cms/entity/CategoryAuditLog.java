package com.cms.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 分类变更审批留痕实体（对应表 cms_category_audit_log）。
 *
 * <p>审批记录需永久保存、不做逻辑删除，因此不继承 {@link BaseEntity}。
 * {@code changeType} 见 {@link com.cms.enums.ChangeTypeEnum}，
 * {@code auditResult} 见 {@link com.cms.enums.AuditResultEnum}。</p>
 */
@Data
@TableName("cms_category_audit_log")
public class CategoryAuditLog implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 审批记录ID，主键，自增 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 分类ID */
    private Long categoryId;

    /** 变更类型：1新增 2编辑 3启用 4停用 5删除（见 ChangeTypeEnum） */
    private Integer changeType;

    /** 申请人ID */
    private Long applicantId;

    /** 申请人姓名（冗余，便于列表直接展示） */
    private String applicantName;

    /** 审批人ID，未审批为空 */
    private Long approverId;

    /** 审批人姓名（冗余） */
    private String approverName;

    /** 审批结论：0待审批 1通过 2驳回（见 AuditResultEnum） */
    private Integer auditResult;

    /** 审批意见 */
    private String auditOpinion;

    /** 变更内容快照（前后值 JSON），用于审计回放 */
    private String changeSnapshot;

    /** 申请时间 */
    private Date applyTime;

    /** 审批时间 */
    private Date auditTime;

    /** 记录创建时间 */
    private Date createTime;
}
