package com.lab.cms.vo;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 审批工单视图对象（列表 + 详情共用）。
 *
 * <p>比实体多带四个"人的名字"与一个"角色名"：
 * {@code applicantName / targetUserName / approverName / targetRoleName}。
 * 这些都由一条 JOIN 带出，而不是列表里逐条再查（N+1）。
 * 冗余存名字也是审批类业务的标准做法 —— 申请人改名后，历史工单应显示当时的名字。
 */
@Data
public class ApplyVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;
    private String applyNo;
    /** 类型：1=角色申请 2=权限变更 3=权限回收 */
    private Integer applyType;
    private String applyTypeDesc;
    private Long applicantId;
    private String applicantName;
    private Long targetUserId;
    private String targetUserName;
    private Long targetRoleId;
    private String targetRoleName;
    /** 申请内容（角色ID列表 / 权限ID列表） */
    private String applyContent;
    /** 内容的中文描述，如 "投稿人" 或 "标签新增、标签修改" */
    private String contentDesc;
    private String beforeContent;
    private String applyReason;
    /** 状态：0=已申请 1=审批中 2=已通过 3=已驳回 4=已撤销 */
    private Integer status;
    private String statusDesc;
    private Long approverId;
    private String approverName;
    private String approveOpinion;
    private LocalDateTime approveTime;
    private LocalDateTime createTime;

    /** 乐观锁版本号（每次状态变更 +1；前端可用它做"数据已过期，请刷新"的判断） */
    private Integer version;
}
