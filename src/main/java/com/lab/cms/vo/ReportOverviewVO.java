package com.lab.cms.vo;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 统计报表概览出参（实时计算，不落库）。
 *
 * <h3>本 VO 与 {@code sys_report} 表的关系</h3>
 * <p>⚠️ 合并后两者<b>不再同构</b>，别再把本 VO 当成"要写进表里的那一行"。
 * <ul>
 *   <li>本 VO 是"<b>现在算一次给你看</b>"：一份嵌套的对象图
 *       （总数 + 两个分布数组），适合前端直接渲染一个看板。</li>
 *   <li>{@code sys_report} 是"<b>按天存下来的扁平指标</b>"：
 *       一行一个数字，靠 {@code metric_code} 区分。</li>
 * </ul>
 * <p>合并前本 VO 会被序列化成 JSON 存进 {@code result_json}，
 * 所以"同构"是当时的正确设计；那一列已经不存在了，
 * 现在的对应关系是 {@code ReportServiceImpl#recalculate} 里的九个指标码，
 * 而不是本 VO 的字段名。
 *
 * <p>为什么还要两套：报表的价值在读历史 —— "上周的发布量是多少"必须查指标，
 * 实时算出来的永远是"此刻"。指标按 {@code stat_date} 分日，天然是一条时间序列。
 *
 * <h3>⚠️ {@link #articleStatusDistribution} 里会包含"计数为 0 的状态"吗</h3>
 * <p><b>不会</b>。SQL 是 {@code GROUP BY status}，没有文章的状态不会出现。
 * 这是刻意的，且比"补齐 10 个状态"更有信息量：
 * 出现即代表有数据，10 个全 0 的行堆在一起反而看不出哪个是空的。
 * <p>前端画饼图时如果要固定扇区顺序，按 {@link StatusCountVO#status} 排序即可
 * （本接口已按 status 升序返回）。
 */
@Data
public class ReportOverviewVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 文章总数（已逻辑删除的计入吗？—— 不计，见 {@code ReportServiceImpl} 的说明）。 */
    private Long articleTotal;

    /** 文章按状态分布（按 status 升序；无数据的状态不出现）。 */
    private List<StatusCountVO> articleStatusDistribution;

    /** 分类总数。 */
    private Long categoryTotal;

    /** 文章按分类分布（按篇数倒序，只取前 N 个）。 */
    private List<LabelCountVO> categoryDistribution;

    /** 标签总数。 */
    private Long tagTotal;

    /** 已建立的文章-标签关联数（即"打标动作"的总和）。 */
    private Long articleTagTotal;

    /**
     * 统计粒度：固定 {@code day}。
     * <p>⚠️ 与 {@code sys_report.stat_period} 同一口径 —— 是"粒度"，不是"2026-11"这种月份文本。
     */
    private String statPeriod;

    /** 统计日期（概览对应的那一天）。 */
    private LocalDate statDate;

    /** 本次统计生成时刻。 */
    private LocalDateTime generatedAt;
}
