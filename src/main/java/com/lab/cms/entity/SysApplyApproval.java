package com.lab.cms.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 申请审批实体，对应表 {@code sys_apply_approval}（六张核心表中的"审批主表"）。
 *
 * <h3>三类工单共用一张表</h3>
 * <p>{@code apply_type} 区分：1=角色申请、2=权限变更、3=权限回收。
 * 三者的字段高度重合（都有申请人、目标对象、理由、状态、审批人），
 * 合成一张表可以复用同一套状态机与同一套审批接口；
 * 差异部分用 {@code apply_content} / {@code before_content} 两个文本字段承载。
 *
 * <h3>为什么"审批流水"要单独一张表</h3>
 * <p>主表只能记住"最后一次审批结果"。而真实的审批要能回答
 * "谁在什么时候领取了、驳回过一次吗、通过后是什么时候生效的" ——
 * 这类过程信息是多条的，只能放进 {@link SysApplyApprovalLog}。
 * 这也是任务书里"回收留痕"要求的落地方式。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_apply_approval")
public class SysApplyApproval extends com.lab.cms.base.BaseEntity {

    private static final long serialVersionUID = 1L;

    /** 工单号，如 AP202611100001（唯一索引 uk_apply_no） */
    @TableField("apply_no")
    private String applyNo;

    /** 类型：1=角色申请 2=权限变更 3=权限回收 */
    @TableField("apply_type")
    private Integer applyType;

    /** 申请人ID */
    @TableField("applicant_id")
    private Long applicantId;

    /** 目标用户ID（角色申请=申请人本人；回收=被回收人；权限变更=申请人） */
    @TableField("target_user_id")
    private Long targetUserId;

    /** 目标角色ID */
    @TableField("target_role_id")
    private Long targetRoleId;

    /** 申请内容：角色申请=角色ID列表；权限变更=权限ID列表 */
    @TableField("apply_content")
    private String applyContent;

    /** 变更前快照（权限变更/回收用，便于对比与回滚） */
    @TableField("before_content")
    private String beforeContent;

    /** 申请理由 */
    @TableField("apply_reason")
    private String applyReason;

    /** 状态：0=已申请 1=审批中 2=已通过 3=已驳回 4=已撤销 */
    @TableField("status")
    private Integer status;

    /** 审批人ID */
    @TableField("approver_id")
    private Long approverId;

    /** 审批意见（驳回必填） */
    @TableField("approve_opinion")
    private String approveOpinion;

    /** 审批时间 */
    @TableField("approve_time")
    private LocalDateTime approveTime;

    /** 生效起始时间（仅临时授权工单使用） */
    @TableField("effect_start_time")
    private LocalDateTime effectStartTime;

    /** 生效截止时间（仅临时授权工单使用；到期由定时任务自动回收并回写流水） */
    @TableField("effect_end_time")
    private LocalDateTime effectEndTime;

    /**
     * 乐观锁版本号。
     *
     * <p>两个管理员同时点"通过"时，MySQL 的 `UPDATE ... WHERE id=? AND version=?`
     * 只会让其中一个成功（受影响行数 0 的那个直接报"工单已被处理"），
     * 从而避免"同一张工单被执行两次授权"。
     */
    @com.baomidou.mybatisplus.annotation.Version
    @TableField("version")
    private Integer version;
}
