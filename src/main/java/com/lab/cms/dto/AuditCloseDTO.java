package com.lab.cms.dto;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Size;
import java.io.Serializable;

/**
 * 审计告警闭环的入参。
 *
 * <h3>{@code auditResult} 的约束来自哪里</h3>
 * <p>三个约束都不是随手定的：
 * <ul>
 *   <li><b>非空</b>：闭环写一条没有结论的记录，等于"把告警点掉了但没处理"。
 *       审计表里出现这种行，事后无法判断是"确认无风险"还是"敷衍关掉"；</li>
 *   <li><b>≤ 500 字</b>：与 DDL 的 {@code audit_result varchar(500)} 对齐。
 *       不在出参层截断，而在这里拦住 —— 超长让用户改，不要静默截掉半句话；
 *   </li>
 *   <li><b>去掉首尾空格</b>：{@code "   "} 能通过 {@code @NotBlank} 校验吗？不能，
 *       {@code @NotBlank} 本身就忽略纯空白，这类"看起来填了"的空结论会在校验层被拦。</li>
 * </ul>
 */
@Data
public class AuditCloseDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 要闭环的告警 ID（对应 {@code sys_oper_log.id}）。 */
    @NotNull(message = "alertId 不能为空")
    private Long alertId;

    /** 审计结论。 */
    @NotBlank(message = "审计结论不能为空")
    @Size(max = 500, message = "审计结论不能超过 500 字")
    private String auditResult;
}
