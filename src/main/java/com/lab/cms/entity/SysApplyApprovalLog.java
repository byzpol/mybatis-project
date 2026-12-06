package com.lab.cms.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 审批流水实体，对应表 {@code sys_apply_approval_log}（扩展表）。
 *
 * <p>一次审批动作写一条，构成前端"审批时间线"的数据源。
 * 动作取值：{@code SUBMIT / CLAIM / APPROVE / REJECT / CANCEL / EFFECT}。
 *
 * <h3>为什么不继承 BaseEntity</h3>
 * <p>流水是<b>只增不改不删</b>的日志型数据：没有 update_by、没有逻辑删除。
 * 硬套 BaseEntity 会多出四个永远不会被写的列，反而让人误以为可以改。
 * 审计型数据"只追加"这条约束，用表结构表达最直白。
 */
@Data
@TableName("sys_apply_approval_log")
public class SysApplyApprovalLog implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 动作：提交 */
    public static final String ACTION_SUBMIT = "SUBMIT";
    /** 动作：领取 */
    public static final String ACTION_CLAIM = "CLAIM";
    /** 动作：通过 */
    public static final String ACTION_APPROVE = "APPROVE";
    /** 动作：驳回 */
    public static final String ACTION_REJECT = "REJECT";
    /** 动作：撤销 */
    public static final String ACTION_CANCEL = "CANCEL";
    /** 动作：生效（授权/回收已落库） */
    public static final String ACTION_EFFECT = "EFFECT";
    /** 动作：到期回收（临时授权到期，由定时任务自动执行） */
    public static final String ACTION_EXPIRE = "EXPIRE";

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 工单ID */
    @TableField("apply_id")
    private Long applyId;

    /** 动作 */
    @TableField("action")
    private String action;

    /** 操作人ID */
    @TableField("operator_id")
    private Long operatorId;

    /** 操作人昵称（冗余存一份，避免历史记录随改名而失真） */
    @TableField("operator_name")
    private String operatorName;

    /** 意见/说明 */
    @TableField("opinion")
    private String opinion;

    /** 发生时间 */
    @TableField("create_time")
    private LocalDateTime createTime;
}
