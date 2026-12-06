package com.lab.cms.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lab.cms.common.result.PageQuery;
import com.lab.cms.common.result.PageResult;
import com.lab.cms.entity.SysOperLog;
import com.lab.cms.mapper.SysOperLogMapper;
import com.lab.cms.service.OperLogService;
import com.lab.cms.util.CsvUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 操作日志服务实现。
 *
 * <h3>⚠️ 为什么写入用 REQUIRES_NEW</h3>
 * <p>日志必须"即使主业务失败也留下记录"（尤其失败的业务动作才是最该审计的）。
 * 若和主业务共用一个事务，主业务抛异常回滚时日志会一起消失。
 *
 * <h3>查询与导出共用一套条件</h3>
 * <p>条件（模块 / 操作人 / 时间范围）抽成 {@link #buildWrapper}，
 * 避免"页面上筛出来的"和"导出出来的"不一致 —— 这是导出类功能最常见的低级 bug。
 *
 * <h3>⚠️⚠️ 合并后列名变了，本类是最容易踩的地方</h3>
 * <p>本类有大量<b>字符串形式的列名</b>（{@code QueryWrapper.like("oper_name", ...)}）
 * 和<b>按方法名取值的实体访问</b>（{@code row.getOperIp()}）。
 * 前者的错误只能在运行时报 {@code Unknown column}，
 * 后者的错误编译期就能发现 —— 所以这里<b>全部改成新列名</b>，逐个对照：
 * <pre>
 *   oper_name  → user_name      操作人账号
 *   oper_ip    → client_ip      客户端 IP
 *   oper_time  → create_time    操作时间（该列已删除，用审计列）
 *   oper_type  → action         操作类型
 *   request_url→ request_uri    请求路径
 *   cost_time  → cost_ms        耗时
 *   status     → result_status  结果（1 成功 / 0 失败，取值不变）
 * </pre>
 */
@Service
public class OperLogServiceImpl implements OperLogService {

    private static final Logger log = LoggerFactory.getLogger(OperLogServiceImpl.class);

    /** 单次导出上限 */
    private static final int EXPORT_LIMIT = 10000;

    @Autowired
    private SysOperLogMapper sysOperLogMapper;

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void record(SysOperLog operLog) {
        if (operLog == null) {
            return;
        }
        try {
            // ⚠️ 不再补 oper_time：该列已删除，时间由 create_time 承担
            //    （表定义 DEFAULT CURRENT_TIMESTAMP + AuditMetaObjectHandler 双保险）
            sysOperLogMapper.insert(operLog);
        } catch (Exception e) {
            log.warn("操作日志写库失败（已降级为文件日志）：module={}，原因={}",
                    operLog.getModule(), e.getMessage());
        }
    }

    @Override
    public PageResult<SysOperLog> page(PageQuery query, String module, String operName) {
        return page(query, module, operName, null, null);
    }

    @Override
    public PageResult<SysOperLog> page(PageQuery query, String module, String operName,
                                       LocalDateTime beginTime, LocalDateTime endTime) {
        query.normalize();
        Page<SysOperLog> page = new Page<>(query.getPage(), query.getSize());
        return PageResult.of(sysOperLogMapper.selectPage(page,
                buildWrapper(module, operName, beginTime, endTime)));
    }

    @Override
    public byte[] exportCsv(String module, String operName,
                            LocalDateTime beginTime, LocalDateTime endTime, int limit) {
        int safeLimit = limit <= 0 ? EXPORT_LIMIT : Math.min(limit, EXPORT_LIMIT);
        QueryWrapper<SysOperLog> wrapper = buildWrapper(module, operName, beginTime, endTime);
        wrapper.orderByDesc("id").last("LIMIT " + safeLimit);
        List<SysOperLog> rows = sysOperLogMapper.selectList(wrapper);

        List<String> headers = Arrays.asList(
                "ID", "模块", "操作类型", "操作描述", "请求方法", "请求地址",
                "操作人", "操作IP", "耗时(ms)", "结果", "失败原因", "操作时间");
        List<List<String>> cells = new ArrayList<>();
        for (SysOperLog row : rows) {
            cells.add(Arrays.asList(
                    str(row.getId()),
                    row.getModule(),
                    row.getAction(),
                    row.getOperDesc(),
                    row.getRequestMethod(),
                    row.getRequestUri(),
                    row.getUserName(),
                    row.getClientIp(),
                    row.getCostMs() == null ? "" : String.valueOf(row.getCostMs()),
                    row.getResultStatus() == null ? ""
                            : (row.getResultStatus() == 1 ? "成功" : "失败"),
                    row.getErrorMsg(),
                    row.getCreateTime() == null ? "" : row.getCreateTime().toString()));
        }
        log.info("导出操作日志 CSV | 行数={} | 条件：module={} operName={} 时间={}~{}",
                rows.size(), module, operName, beginTime, endTime);
        return CsvUtil.buildWithBom(headers, cells);
    }

    @Override
    public List<SysOperLog> listForExport(String module, String operName,
                                          LocalDateTime beginTime, LocalDateTime endTime, int limit) {
        int safeLimit = limit <= 0 ? EXPORT_LIMIT : Math.min(limit, EXPORT_LIMIT);
        QueryWrapper<SysOperLog> wrapper = buildWrapper(module, operName, beginTime, endTime);
        wrapper.orderByDesc("id").last("LIMIT " + safeLimit);
        return sysOperLogMapper.selectList(wrapper);
    }

    /**
     * 查询与导出共用的条件构造。
     *
     * <p>⚠️ 这里的列名是<b>字符串</b>，写错不会编译报错，只在运行时炸。
     * 三个列名必须与 {@code 01-schema.sql} 逐字一致：
     * {@code module} / {@code user_name} / {@code create_time}。
     */
    private QueryWrapper<SysOperLog> buildWrapper(String module, String operName,
                                                  LocalDateTime beginTime, LocalDateTime endTime) {
        QueryWrapper<SysOperLog> wrapper = new QueryWrapper<>();
        if (module != null && !module.trim().isEmpty()) {
            wrapper.like("module", module.trim());
        }
        if (operName != null && !operName.trim().isEmpty()) {
            wrapper.like("user_name", operName.trim());
        }
        if (beginTime != null) {
            wrapper.ge("create_time", beginTime);
        }
        if (endTime != null) {
            wrapper.lt("create_time", endTime);
        }
        return wrapper;
    }

    private String str(Long v) {
        return v == null ? "" : String.valueOf(v);
    }
}
