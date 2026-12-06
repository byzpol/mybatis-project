package com.lab.cms.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.lab.cms.base.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 操作日志实体，对应表 {@code sys_oper_log}。
 *
 * <p>由 {@code WebLogAspect} 拦截 {@code @OperLog} 注解的方法后写入。
 *
 * <h3>⚠️⚠️ 合并后本表字段整体换成了 D（审计域）的口径</h3>
 * <p>A 原来是 13 字段的"纯记录"设计：{@code oper_type / request_url / request_param /
 * oper_id / oper_name / oper_ip / cost_time / status / oper_time}。
 * D 的审计域需要"日志能被审计闭环"，于是扩成 22 字段，多了三组：
 *
 * <ol>
 *   <li><b>链路</b>：{@code trace_id}（5 秒内相同 {@code trace_id + uri} 视为重复提交，
 *       可去重）、{@code resp_code}（统一返回体的 code）。</li>
 *   <li><b>审计状态机</b>：{@code log_state}（0 已采集 → 1 已匹配 → 2 已告警 →
 *       3 审计中 → 4 已闭环）。</li>
 *   <li><b>告警处置</b>：{@code rule_code}（命中的规则）、{@code alert_level}（1 低 / 2 中 / 3 高）、
 *       {@code auditor_id}（认领人）、{@code audit_result}（结论）、{@code close_time}（闭环时间）。</li>
 * </ol>
 *
 * <p><b>改名对照</b>（旧名在本表已不存在，写旧名会在运行时报 {@code Unknown column}）：
 * <pre>
 *   oper_type     → action
 *   request_url   → request_uri
 *   request_param → req_param
 *   oper_id       → user_id
 *   oper_name     → user_name
 *   oper_ip       → client_ip
 *   cost_time     → cost_ms
 *   status        → result_status   （取值不变：1 成功 / 0 失败）
 *   oper_time     → （删除，用 create_time）*
 * </pre>
 * *⚠️ {@code create_time} 的语义变了：原来它是"这条日志被写入的时间"，
 * 现在它<b>就是操作发生时间</b>（表定义 {@code DEFAULT CURRENT_TIMESTAMP}，
 * 且日志是写时即刻插入，两者差值在毫秒级）。所以不要为了"兼容"再保留一个
 * {@code oper_time} —— 两列会让"按时间查日志"必须记住用哪一列。
 *
 * <h3>⚠️ 本表不参与业务更新（除了审计处置）</h3>
 * <p>日志本身是<b>只增不改</b>的（append-only）。唯一的合法更新是审计域把
 * {@code log_state / auditor_id / audit_result / close_time} 往前推 ——
 * 这是 D 的审计处置接口的职责，其他任何业务代码都不应对日志执行 update。
 *
 * <h3>{@code user_id} 与 {@code create_by} 的分工</h3>
 * <p>{@code user_id} 是"这个动作是谁做的"（业务语义，匿名请求时为 null）；
 * {@code create_by} 是"这条日志记录是谁写入的"（审计列，由
 * {@code AuditMetaObjectHandler} 填）。正常情况下两者相同；
 * 定时任务写日志时两者都可能为 null。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_oper_log")
public class SysOperLog extends BaseEntity {

    private static final long serialVersionUID = 1L;

    /** 操作人 ID。未登录/系统操作时为 null。 */
    @TableField("user_id")
    private Long userId;

    /** 操作人账号快照（冗余存储，避免查日志时还要关联用户表）。 */
    @TableField("user_name")
    private String userName;

    /** 业务模块名，取自 {@code @OperLog.module}，如 "文章管理"。 */
    @TableField("module")
    private String module;

    /**
     * 操作类型，取自 {@code OperType.name()}，如 "CREATE" / "AUDIT"。
     * <p>⚠️ 原来是 {@code oper_type}，改名后语义不变：存枚举名，不是中文描述。
     */
    @TableField("action")
    private String action;

    /** 操作描述，取自 {@code @OperLog.desc}，如 "审核文章"。 */
    @TableField("oper_desc")
    private String operDesc;

    /** 请求路径（{@code getRequestURI()} 的结果，只含 path 不含域名）。 */
    @TableField("request_uri")
    private String requestUri;

    /** 请求方法：GET / POST / PUT / DELETE。 */
    @TableField("request_method")
    private String requestMethod;

    /** 请求参数 JSON（脱敏后截断 2000 字符；按 {@code @OperLog.saveParams} 决定是否记录）。 */
    @TableField("req_param")
    private String reqParam;

    /** 响应结果 JSON（默认不记录，按 {@code @OperLog.saveResult} 决定）。 */
    @TableField("response_result")
    private String responseResult;

    /** 统一返回体的 code（如 0 / 12001）。取不到时为 null。 */
    @TableField("resp_code")
    private Integer respCode;

    /**
     * 执行结果：<b>1 成功 / 0 失败</b>。
     * <p>⚠️ 与 {@code sys_login_log.login_status} 的 1/2 <b>不同口径</b>，
     * 两者语义相近但取值不同，不要互相套用。
     */
    @TableField("result_status")
    private Integer resultStatus;

    /** 失败时的异常摘要（截断到 1000 字符）。 */
    @TableField("error_msg")
    private String errorMsg;

    /** 方法耗时（毫秒）。 */
    @TableField("cost_ms")
    private Long costMs;

    /** 客户端 IP（兼容 IPv6，注意 X-Forwarded-For 可被伪造）。 */
    @TableField("client_ip")
    private String clientIp;

    /**
     * 链路 ID：用于"5 秒内相同 {@code trace_id + request_uri} 视为重复提交"的去重。
     * <p>A 侧只生成不消费（去重逻辑属于 D 的审计域），生成规则见
     * {@code WebLogAspect#buildTraceId}。
     */
    @TableField("trace_id")
    private String traceId;

    /**
     * 审计状态：0 已采集 / 1 已匹配 / 2 已告警 / 3 审计中 / 4 已闭环。
     * <p>切面写入时固定为 <b>0（已采集）</b>；后续流转由 D 的审计域驱动。
     *
     * @see com.lab.cms.common.enums.LogStateEnum
     */
    @TableField("log_state")
    private Integer logState;

    /** 命中的审计规则编号（D 的规则引擎填，A 侧为 null）。 */
    @TableField("rule_code")
    private String ruleCode;

    /** 告警等级：1 低 / 2 中 / 3 高（D 的规则引擎填，A 侧为 null）。 */
    @TableField("alert_level")
    private Integer alertLevel;

    /** 认领该条告警的审计人 ID（D 的处置接口填）。 */
    @TableField("auditor_id")
    private Long auditorId;

    /** 审计结论与整改措施（D 的处置接口填）。 */
    @TableField("audit_result")
    private String auditResult;

    /** 审计闭环时间（D 的处置接口填）。 */
    @TableField("close_time")
    private LocalDateTime closeTime;
}
