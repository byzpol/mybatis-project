package com.lab.cms.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 分类变更审批留痕实体（对应表 {@code cms_category_audit_log}）。
 *
 * <p>来源：B 的 {@code com.cms.entity.CategoryAuditLog}，迁包改名而来。
 *
 * <h3>⚠️ 本实体<b>不继承</b> {@link com.lab.cms.base.BaseEntity}</h3>
 * <p>因为这张表<b>根本没有</b> {@code deleted / update_by / update_time} 四列。
 * 它是"只增不改"的流水表：批完就是批完了，谁都不能再改，
 * 所以既不需要软删，也不需要 update 审计字段。表里只有 {@code create_time}。
 *
 * <p>这一点和其它 20 张表都不同 —— 若照着 {@code BaseEntity} 写，
 * MP 会在 INSERT 时自动带上 {@code deleted=0} 之类不存在的列，直接报 1054。
 * 判断"某张表该不该继承 BaseEntity"的唯一依据是
 * {@code information_schema.COLUMNS} 里有没有那四列，不是名称像不像。
 *
 * <h3>列与字段的对应（13 列）</h3>
 * <pre>
 * id / category_id / change_type / applicant_id / applicant_name /
 * approver_id / approver_name / audit_result / audit_opinion /
 * change_snapshot / apply_time / audit_time / create_time
 * </pre>
 *
 * <h3>取值口径（与 {@code 01-schema.sql} 注释已同步）</h3>
 * <ul>
 *   <li>{@code change_type}：1新增 2编辑 3启用 4停用 5删除 —— 见
 *       {@link com.lab.cms.common.enums.ChangeTypeEnum}</li>
 *   <li>{@code audit_result}：<b>0待审批</b> 1通过 2驳回 —— 见
 *       {@link com.lab.cms.common.enums.AuditResultEnum}。
 *       ⚠️ "0" 很容易被漏：建表注释原来只写了 1/2，
 *       而"待审批"恰恰是筛列表时最常用的那个值</li>
 * </ul>
 */
@Data
@TableName("cms_category_audit_log")
public class CmsCategoryAuditLog implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 审批记录 ID，主键，自增 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 分类 ID */
    private Long categoryId;

    /** 变更类型：1新增 2编辑 3启用 4停用 5删除（见 ChangeTypeEnum） */
    private Integer changeType;

    /** 申请人 ID */
    private Long applicantId;

    /** 申请人姓名（冗余，列表直接展示，免得再连表） */
    private String applicantName;

    /** 审批人 ID，未审批时为 null */
    private Long approverId;

    /** 审批人姓名（冗余） */
    private String approverName;

    /** 审批结论：0待审批 1通过 2驳回（见 AuditResultEnum） */
    private Integer auditResult;

    /** 审批意见（驳回时必填，由业务层校验） */
    private String auditOpinion;

    /**
     * 变更快照（前后值 JSON）。
     * <p>⚠️ 库里列类型是 {@code JSON} 不是 {@code TEXT}：
     * 写进去的字符串必须是<b>合法 JSON</b>，否则 MySQL 直接报 3140。
     * 所以本字段永远由 {@code JsonUtils.toJson(...)} 产出，不接受手拼。
     */
    private String changeSnapshot;

    /** 申请时间 */
    private LocalDateTime applyTime;

    /** 审批完成时间，未审批时为 null */
    private LocalDateTime auditTime;

    /** 记录创建时间（列默认 CURRENT_TIMESTAMP） */
    private LocalDateTime createTime;
}
