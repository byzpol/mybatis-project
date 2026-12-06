package com.lab.cms.vo;

import lombok.Data;

import java.io.Serializable;

/**
 * 审批看板统计（一屏看清"积压了多少、通过率多少"）。
 */
@Data
public class ApplyStatsVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 全部工单数 */
    private Long total;
    /** 已申请（待领取） */
    private Long submitted;
    /** 审批中 */
    private Long processing;
    /** 已通过 */
    private Long approved;
    /** 已驳回 */
    private Long rejected;
    /** 已撤销 */
    private Long canceled;

    /** 角色申请数 */
    private Long roleApplyCount;
    /** 权限变更数 */
    private Long permChangeCount;
    /** 权限回收数 */
    private Long permRecoverCount;

    /** 通过率（已通过 / 已处理，0~1，保留两位） */
    private Double approveRate;
}
