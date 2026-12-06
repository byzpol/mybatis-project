package com.lab.cms.dto;

import com.lab.cms.common.result.PageQuery;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 审批工单查询入参。
 *
 * <h3>onlyMine / onlyTodo 为什么由后端决定而不是前端自由传</h3>
 * <p>两个开关影响的是"能看到哪些工单"，属于数据范围的一部分：
 * {@code onlyMine=true} 时强制按当前用户过滤（"我的申请"）；
 * {@code onlyTodo=true} 时只看待办（status ∈ {已申请, 审批中} 且不是自己提交的）。
 * 前端传 true 只会<b>收窄</b>范围，不会扩张，所以是安全的。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class ApplyQueryDTO extends PageQuery {

    private static final long serialVersionUID = 1L;

    /** 工单号（精确/前缀） */
    private String applyNo;

    /** 类型：1=角色申请 2=权限变更 3=权限回收 */
    private Integer applyType;

    /** 状态：0=已申请 1=审批中 2=已通过 3=已驳回 4=已撤销 */
    private Integer status;

    /** 申请人ID */
    private Long applicantId;

    /** 目标用户ID */
    private Long targetUserId;

    /** 只看我提交的 */
    private Boolean onlyMine;

    /** 只看待我审批的 */
    private Boolean onlyTodo;
}
