package com.lab.cms.dto;

import lombok.Data;

import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Size;
import java.io.Serializable;
import java.util.Map;

/**
 * 提交异步导出任务。
 *
 * <h3>为什么参数用 {@code Map} 而不是各类型独立的 DTO</h3>
 * <p>任务中心要支持多种导出。若为每种导出定义一个 DTO，任务表、控制器、执行器都要跟着长。
 * 这里用"类型 + 条件键值对"，条件原样存进 {@code params_json}：
 * <ul>
 *   <li>列表页能显示"按什么条件导的"，出问题可复现；</li>
 *   <li>新增导出类型时不必改表、不必改接口签名；</li>
 *   <li>键名在执行器里按类型校验（未知键忽略，避免把任意参数塞进来）。</li>
 * </ul>
 *
 * <p>⚠️ 条件值只做"筛选"，<b>绝不能用来绕过权限</b>：数据范围仍由当前登录用户推导。
 */
@Data
public class ExportTaskSubmitDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 类型：1=用户导出 2=操作日志导出 */
    @NotNull(message = "导出类型不能为空")
    @Min(value = 1, message = "导出类型取值为 1~2")
    @Max(value = 2, message = "导出类型取值为 1~2")
    private Integer taskType;

    /** 任务名称（可空；为空时按类型自动生成） */
    @Size(max = 100, message = "任务名称长度不能超过 100")
    private String taskName;

    /**
     * 筛选条件（可空）。
     * <p>用户导出支持：username / nickname / phone / status / deptId / roleId；
     * 操作日志支持：module / operName / beginTime / endTime。
     */
    private Map<String, String> params;
}
