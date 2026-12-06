package com.lab.cms.common.enums;

import lombok.Getter;

/**
 * 导出任务状态机。
 *
 * <pre>
 *   0 排队 ──▶ 1 执行中 ──▶ 2 成功
 *                 │            │
 *                 └──▶ 3 失败  │
 *                              ▼
 *                          4 已过期（文件被清理）
 * </pre>
 *
 * <h3>为什么也要状态机</h3>
 * <p>任务由<b>后台线程</b>推进，前端可能同时点"取消/删除"，也可能定时清理刚好扫到它。
 * 与审批工单同理：状态迁移集中判定，避免"已成功的任务被标成失败"、"过期任务又被执行"。
 */
@Getter
public enum ExportTaskStatus {

    /** 排队中：已入库，等线程池调度 */
    QUEUED(0, "排队中"),

    /** 执行中：已开始写文件 */
    RUNNING(1, "执行中"),

    /** 成功：文件已生成，可下载 */
    SUCCESS(2, "成功"),

    /** 失败：异常中断，error_msg 记录原因 */
    FAILED(3, "失败"),

    /** 已过期：文件已按保留策略删除 */
    EXPIRED(4, "已过期");

    private final Integer code;
    private final String desc;

    ExportTaskStatus(Integer code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    public static ExportTaskStatus of(Integer code) {
        if (code == null) {
            return null;
        }
        for (ExportTaskStatus s : values()) {
            if (s.code.equals(code)) {
                return s;
            }
        }
        return null;
    }

    /**
     * 是否允许迁移到目标状态。
     * <ul>
     *   <li>排队 → 执行中（线程池取到任务）</li>
     *   <li>排队 → 失败（线程池拒绝/启动即异常）</li>
     *   <li>执行中 → 成功 / 失败</li>
     *   <li>成功 / 失败 → 已过期（清理任务删了文件）</li>
     * </ul>
     */
    public boolean canTransitTo(ExportTaskStatus target) {
        if (target == null) {
            return false;
        }
        switch (this) {
            case QUEUED:
                return target == RUNNING || target == FAILED;
            case RUNNING:
                return target == SUCCESS || target == FAILED;
            case SUCCESS:
            case FAILED:
                return target == EXPIRED;
            default:
                // 已过期是终态
                return false;
        }
    }

    public boolean isFinal() {
        return this == EXPIRED;
    }

    /** 是否"已有结果"（可下载或已失败），用于列表前端置灰判断 */
    public boolean isSettled() {
        return this == SUCCESS || this == FAILED || this == EXPIRED;
    }
}
