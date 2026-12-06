package com.lab.cms.vo;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 审批流水视图对象（时间线的一个节点）。
 */
@Data
public class ApplyLogVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;
    /** 动作码：SUBMIT / CLAIM / APPROVE / REJECT / CANCEL / EFFECT */
    private String action;
    /** 动作中文：提交 / 领取 / 通过 / 驳回 / 撤销 / 生效 */
    private String actionDesc;
    private Long operatorId;
    private String operatorName;
    private String opinion;
    private LocalDateTime createTime;
}
