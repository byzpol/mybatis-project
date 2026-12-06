package com.lab.cms.service;

import com.lab.cms.common.result.PageResult;
import com.lab.cms.common.result.PageQuery;
import com.lab.cms.entity.SysOperLog;

/**
 * 操作日志服务（{@code @OperLog} 切面写库、审计页查询）。
 *
 * <p>正式项目里这块属于成员D 的"日志与审计"业务域。本工程为了让
 * "授权 / 回收 / 审批"这些高危动作<b>有据可查</b>，实现了一个简化版：
 * 记录模块、动作、操作人、IP、参数摘要、耗时、成败。
 */
public interface OperLogService {

    /** 写入一条操作日志（独立事务，主业务回滚不影响留痕） */
    void record(SysOperLog operLog);

    /** 分页查询操作日志（不带时间范围，保留给旧调用方） */
    PageResult<SysOperLog> page(PageQuery query, String module, String operName);

    /**
     * 分页查询操作日志（带时间范围，左闭右开）。
     */
    PageResult<SysOperLog> page(PageQuery query, String module, String operName,
                                java.time.LocalDateTime beginTime, java.time.LocalDateTime endTime);

    /**
     * 导出操作日志为 CSV（复用 CsvUtil：BOM + 公式注入转义）。
     *
     * @param limit 最大行数（SQL 层 LIMIT，避免查全表）
     */
    byte[] exportCsv(String module, String operName,
                     java.time.LocalDateTime beginTime, java.time.LocalDateTime endTime,
                     int limit);

    /**
     * 导出用列表（异步任务调用）：条件与 {@link #exportCsv} 一致。
     */
    java.util.List<com.lab.cms.entity.SysOperLog> listForExport(String module, String operName,
                                                                java.time.LocalDateTime beginTime,
                                                                java.time.LocalDateTime endTime,
                                                                int limit);
}
