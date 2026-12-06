package com.lab.cms.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.lab.cms.base.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 统计指标实体，对应表 {@code sys_report}。
 *
 * <h2>⚠️ 这张表是<b>指标-值</b>结构，不是"报表快照"结构</h2>
 * <p>合并前本类存的是"一份报表快照"：{@code report_name} / {@code report_type} /
 * {@code result_json}（一整段 JSON）/ {@code generator_id} / {@code generate_time}，
 * 一行 = 某次生成的一份报表。
 *
 * <p>合并后按 D 的口径改成<b>一行一个指标值</b>：
 *
 * <pre>
 * (stat_dim, stat_period, metric_code, stat_date) → metric_value
 * ('content', 'day',       'article_publish_cnt', '2026-10-05') → 3
 * </pre>
 *
 * <p><b>为什么换成这种结构</b>：快照式要回答"本月发布量比上月多多少"，
 * 得把两段 JSON 反序列化再逐字段比；指标式只是一句
 * {@code WHERE metric_code='article_publish_cnt' AND stat_date BETWEEN ...}。
 * 后者能被 SQL 直接聚合、能被索引命中，也是数据仓库里指标表的通行做法。
 *
 * <h2>⚠️ 五个业务列的语义（照抄库表，不要凭列名猜）</h2>
 * <table border="1">
 *   <tr><th>列</th><th>类型</th><th>语义</th><th>取值示例</th></tr>
 *   <tr><td>{@code stat_dim}</td><td>varchar(30) NOT NULL</td>
 *       <td><b>统计维度</b>（哪一类指标）</td><td>{@code content} / {@code audit} / {@code user} / {@code oper}</td></tr>
 *   <tr><td>{@code stat_period}</td><td>varchar(20) NOT NULL</td>
 *       <td><b>统计粒度</b>，不是"哪个月"</td><td>{@code day} / {@code week} / {@code month}</td></tr>
 *   <tr><td>{@code metric_code}</td><td>varchar(50) NOT NULL</td>
 *       <td>指标码（蛇形小写）</td><td>{@code article_publish_cnt}</td></tr>
 *   <tr><td>{@code metric_value}</td><td>decimal(18,2) NOT NULL</td>
 *       <td>指标值。<b>整数值也用 BigDecimal</b> —— 列类型是 DECIMAL，
 *           用 Long 接会在 {@code audit_avg_cost_ms} 这类小数值上丢精度</td>
 *       <td>{@code 3.00}</td></tr>
 *   <tr><td>{@code stat_date}</td><td>date NOT NULL</td>
 *       <td><b>统计日期</b>（粒度内的代表日）。"哪个月"由它推出，
 *           不由 {@code stat_period} 表达</td><td>{@code 2026-10-05}</td></tr>
 * </table>
 *
 * <p>⚠️ 最容易错的一条：{@code stat_period} 存的是 <b>{@code 'day'}</b>，
 * 不是 <b>{@code '2026-10'}</b>。原 A 的实现把"2026-11"这种月份写进这一列，
 * 与种子数据（{@code 'day'}）和唯一键语义都对不上。
 *
 * <h2>⚠️ 唯一键 {@code uk_report(stat_dim, stat_period, metric_code, stat_date)}</h2>
 * <p>这个唯一键<b>不含 {@code deleted}</b>，由此产生两条必须遵守的约束：
 * <ol>
 *   <li><b>重算必须走 upsert</b>（{@code INSERT ... ON DUPLICATE KEY UPDATE}），
 *       不能"先 insert 再看情况"。同一个四元组重复写会直接 1062。
 *       实现见 {@code SysReportMapper#upsertMetric}。</li>
 *   <li><b>本表不做逻辑删除</b>。逻辑删除把 {@code deleted} 置 1 但行还在，
 *       再想插入同一四元组就撞唯一键 —— 于是"删不掉、也写不回"。
 *       指标是可重算的派生数据，要"删"就重算覆盖，
 *       确需清理时用物理 DELETE。</li>
 * </ol>
 *
 * <h2>归属</h2>
 * <p>本表归 <b>D（日志统计域）</b>。A 侧只提供 {@code /reports/overview} 的实时计算
 * 与一次"重算并落指标"的入口，不定义指标含义的最终解释权。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_report")
public class SysReport extends BaseEntity {

    private static final long serialVersionUID = 1L;

    /**
     * 统计维度：{@code content} 内容 / {@code audit} 审核 / {@code user} 用户 / {@code oper} 操作。
     * <p>⚠️ 是小写字符串，不是数字枚举 —— 与库表种子一致。
     */
    @TableField("stat_dim")
    private String statDim;

    /**
     * 统计粒度：{@code day} / {@code week} / {@code month}。
     * <p>⚠️ 不是"2026-10"这种周期文本。
     */
    @TableField("stat_period")
    private String statPeriod;

    /** 指标码，如 {@code article_publish_cnt}。 */
    @TableField("metric_code")
    private String metricCode;

    /** 指标值。 */
    @TableField("metric_value")
    private BigDecimal metricValue;

    /** 统计日期。 */
    @TableField("stat_date")
    private LocalDate statDate;
}
