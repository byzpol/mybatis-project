package com.lab.cms.dto;

import lombok.Data;

import javax.validation.constraints.NotNull;
import java.io.Serializable;

/**
 * 认领审计告警的入参。
 *
 * <h3>为什么只有一个字段还要建 DTO</h3>
 * <p>D 原实现用的是 {@code @RequestBody Map<String, Object> body}，
 * 然后 {@code Long.valueOf(String.valueOf(body.get("alertId")))}。
 * 那样写有三个问题：
 * <ol>
 *   <li><b>缺字段时抛的是 {@code NumberFormatException}</b>（{@code "null"} 转 Long 失败），
 *       落到全局异常处理器变成 500，而不是 400 参数错误；</li>
 *   <li>前端传 {@code "1"}（字符串）和 {@code 1}（数字）行为不同，没有契约；</li>
 *   <li>Swagger/接口文档里这个端点没有请求体结构，只能读源码。</li>
 * </ol>
 * <p>一个字段的 DTO 是廉价契约：{@code @NotNull} 让"没传"变成 400，
 * 类型让 Jackson 负责转换，失败也是 400。
 */
@Data
public class AuditClaimDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 要认领的日志 ID（即告警 ID，对应 {@code sys_oper_log.id}）。 */
    @NotNull(message = "alertId 不能为空")
    private Long alertId;
}
