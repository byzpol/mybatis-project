package com.lab.cms.common.enums;

import lombok.Getter;

import java.util.Arrays;

/**
 * 操作日志的审计状态枚举（5 态），对应 {@code sys_oper_log.log_state}。
 *
 * <h3>状态机</h3>
 * <pre>
 *   COLLECTED(0) ──规则匹配──▶ MATCHED(1) ──触发告警──▶ ALERTED(2)
 *        │                                                  │
 *        │                                          ┌───────┘
 *        │                                          ▼
 *        └────────────── 未命中任何规则 ──────────▶ AUDITING(3) ──出具结论──▶ CLOSED(4)
 * </pre>
 *
 * <h3>谁负责推进这个状态机</h3>
 * <p><b>切面只写 0（已采集）</b>。1→4 的流转全部属于 D 的审计域：
 * 规则引擎（{@code AuditRuleEngine}）匹配后写 1/2，
 * 人工认领后写 3，出具结论并闭环写 4。
 *
 * <p>⚠️ A 侧只负责"采集"这一段，但这不代表状态机可以省 ——
 * 如果切面写 {@code null}，D 的规则引擎就必须处理"未初始化"的第三种情况，
 * 那会让 {@code WHERE log_state = 0} 这种查询静默漏掉刚采集的日志。
 *
 * <h3>为什么 {@code CLOSED} 是唯一的终态</h3>
 * <p>闭环后才允许归档到 {@code sys_oper_log_history}。
 * 没闭环的日志被归档走，等于"审计没做完就把卷宗收起来了"。
 */
@Getter
public enum LogStateEnum {

    /** 已采集：切面刚写入，还没经过任何规则。 */
    COLLECTED(0, "已采集", "info"),

    /** 已匹配：命中了某条审计规则，但未达告警阈值。 */
    MATCHED(1, "已匹配", "warning"),

    /** 已告警：达到告警阈值，等待审计人员认领。 */
    ALERTED(2, "已告警", "danger"),

    /** 审计中：已有人认领，正在核实。 */
    AUDITING(3, "审计中", "warning"),

    /** 已闭环：出具结论并整改完毕，**唯一终态**。 */
    CLOSED(4, "已闭环", "success");

    /** 状态码，与数据库 {@code sys_oper_log.log_state} 严格一致。 */
    private final Integer code;

    /** 中文描述。 */
    private final String description;

    /** 前端 Element Plus {@code el-tag} 的 type。 */
    private final String color;

    LogStateEnum(Integer code, String description, String color) {
        this.code = code;
        this.description = description;
        this.color = color;
    }

    /**
     * 按 code 反查，查不到返回 {@code null}。
     * <p>用于从库里读出的历史数据：一条脏数据不该让整个日志列表 500。
     */
    public static LogStateEnum ofNullable(Integer code) {
        if (code == null) {
            return null;
        }
        return Arrays.stream(values())
                .filter(s -> s.code.equals(code))
                .findFirst()
                .orElse(null);
    }

    /**
     * 取中文描述，未知码返回"未知"。
     */
    public static String descOf(Integer code) {
        LogStateEnum e = ofNullable(code);
        return e == null ? "未知" : e.description;
    }

    /**
     * 取前端标签颜色，未知码返回 {@code info}。
     */
    public static String colorOf(Integer code) {
        LogStateEnum e = ofNullable(code);
        return e == null ? "info" : e.color;
    }

    /** 是否为终态（只有 {@link #CLOSED}）。 */
    public boolean isFinal() {
        return this == CLOSED;
    }

    /** 是否还需要审计人员处理（已告警 或 审计中）。 */
    public boolean isPendingAudit() {
        return this == ALERTED || this == AUDITING;
    }
}
