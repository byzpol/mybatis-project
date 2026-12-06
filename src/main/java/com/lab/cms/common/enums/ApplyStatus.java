package com.lab.cms.common.enums;

import lombok.Getter;

/**
 * 工单状态枚举 + 状态机，对应 {@code sys_apply_approval.status}。
 *
 * <pre>
 *   0 已申请 ──claim──▶ 1 审批中 ──approve──▶ 2 已通过
 *      │                   │
 *      │                   └──reject───▶ 3 已驳回
 *      └──cancel──▶ 4 已撤销
 * </pre>
 *
 * <h3>为什么要有 canTransitTo</h3>
 * <p>"重复审批同一张工单""已驳回的工单又被通过""申请人撤销别人领走的工单"
 * 这三类错误在真实系统里天天发生（双击、并发、用户手滑）。
 * 把合法迁移集中定义在这里，Service 只写一句
 * {@code assertCanTransit(from, to)}，杜绝各接口各写一套 if。
 * 这是本次实现里"用一处集中判断换掉 N 处散落判断"的典型。
 */
@Getter
public enum ApplyStatus {

    /** 已申请：刚提交，等待有人领取 */
    SUBMITTED(0, "已申请", "待审批"),

    /** 审批中：审批人已领取（认领制，防止两人同时审） */
    PROCESSING(1, "审批中", "审批中"),

    /** 已通过：审批同意，且授权/回收已落库 */
    APPROVED(2, "已通过", "已授权"),

    /** 已驳回：审批不同意，必须留驳回意见 */
    REJECTED(3, "已驳回", "已驳回"),

    /** 已撤销：申请人自己在待审/审批中阶段撤回 */
    CANCELED(4, "已撤销", "已撤销");

    private final Integer code;
    private final String desc;
    /** 前端时间线/标签上的展示名（与 desc 略有差异，单独给前端用） */
    private final String tag;

    ApplyStatus(Integer code, String desc, String tag) {
        this.code = code;
        this.desc = desc;
        this.tag = tag;
    }

    /** 按 code 反查 */
    public static ApplyStatus of(Integer code) {
        if (code == null) {
            return null;
        }
        for (ApplyStatus s : values()) {
            if (s.code.equals(code)) {
                return s;
            }
        }
        return null;
    }

    /**
     * 状态机：判断能否从当前状态迁移到目标状态。
     *
     * <p>合法迁移只有四条：
     * <ul>
     *   <li>已申请 → 审批中（领取）</li>
     *   <li>审批中 → 已通过（审批同意）</li>
     *   <li>审批中 → 已驳回（审批驳回）</li>
     *   <li>已申请 / 审批中 → 已撤销（申请人撤回）</li>
     * </ul>
     * <p>除此之外一律非法。特别注意：
     * <b>已通过不能回退</b>（要收回权限请走"权限回收"新工单，保留完整链路），
     * <b>已驳回不能再次通过</b>（要重新申请，避免一张工单反复漂移）。
     */
    public boolean canTransitTo(ApplyStatus target) {
        if (target == null) {
            return false;
        }
        switch (this) {
            case SUBMITTED:
                return target == PROCESSING || target == CANCELED;
            case PROCESSING:
                return target == APPROVED || target == REJECTED || target == CANCELED;
            default:
                // 终态：已通过 / 已驳回 / 已撤销 都不再迁移
                return false;
        }
    }

    /** 是否为终态（终态的工单不再接受任何操作） */
    public boolean isFinal() {
        return this == APPROVED || this == REJECTED || this == CANCELED;
    }
}
