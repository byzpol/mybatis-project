package com.lab.cms.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.lab.cms.common.enums.ArticleStatus;
import com.lab.cms.common.exception.BusinessException;
import com.lab.cms.common.exception.ErrorCode;
import com.lab.cms.entity.CmsArticle;
import com.lab.cms.entity.CmsArticleTag;
import com.lab.cms.entity.CmsCategory;
import com.lab.cms.entity.CmsTag;
import com.lab.cms.entity.SysReport;
import com.lab.cms.mapper.CmsArticleMapper;
import com.lab.cms.mapper.CmsArticleTagMapper;
import com.lab.cms.mapper.CmsCategoryMapper;
import com.lab.cms.mapper.CmsTagMapper;
import com.lab.cms.mapper.ReportStatsMapper;
import com.lab.cms.mapper.SysReportMapper;
import com.lab.cms.service.ReportService;
import com.lab.cms.vo.LabelCountVO;
import com.lab.cms.vo.ReportOverviewVO;
import com.lab.cms.vo.ReportTypeVO;
import com.lab.cms.vo.StatusCountVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 统计报表服务实现。
 *
 * <h2>⚠️ 合并后的两套口径，别混</h2>
 * <table border="1">
 *   <tr><th>方法</th><th>算什么</th><th>落库吗</th><th>数据源</th></tr>
 *   <tr><td>{@link #overview()}</td>
 *       <td>"现在库里有几篇文章、怎么分布的"</td>
 *       <td><b>不落</b>，每次现算</td>
 *       <td>业务表，走 {文}Mapper 的通用计数</td></tr>
 *   <tr><td>{@link #recalculate(String, Long)}</td>
 *       <td>把<b>固定口径</b>的指标算出来写进 {@code sys_report}</td>
 *       <td><b>落</b>，幂等覆盖</td>
 *       <td>{@link ReportStatsMapper} 的聚合 SQL</td></tr>
 * </table>
 *
 * <p>概览回答"此刻是什么样"，指标回答"这一天是什么样"。
 * 后者能被 SQL 按日期切片做趋势，前者不能 —— 所以两者不是重复实现。
 *
 * <h2>⚠️ 本类与 {@code LogServiceImpl} 的分工</h2>
 * <p>日志统计（{@code /logs/stats}）回答"系统最近健康吗"，
 * 报表（{@code /reports/**}）回答"内容库长什么样"。
 * 两者都叫"统计"，但数据源与受众完全不同，分属两个 Service、两个 Controller。
 * 混在一起会让 {@code LogController} 依赖 {@code cms_article} 表，
 * 而"管日志的类居然要读文章表"是明显的边界错误。
 *
 * <h2>归属</h2>
 * <p>{@code sys_report} 与报表域最终归 <b>D</b>。本类是 A 侧的过渡实现：
 * 已经把表结构口径（指标式、upsert、{@code stat_period='day'}）对齐，
 * D 并入时应<b>替换</b>本类而不是在它旁边再加一份
 * —— 否则会出现两个算同一批指标的实现，数字对不上时无从判断信谁。
 */
@Service
public class ReportServiceImpl implements ReportService {

    private static final Logger log = LoggerFactory.getLogger(ReportServiceImpl.class);

    // ==================== 维度码（与 sys_report.stat_dim 原值一致） ====================

    /** 内容维度：文章发布/草稿/审核量/浏览量。 */
    private static final String DIM_CONTENT = "content";
    /** 审核维度：通过/驳回条数。 */
    private static final String DIM_AUDIT = "audit";
    /** 用户维度：登录成功/失败次数。 */
    private static final String DIM_USER = "user";
    /** 操作维度：操作日志总量。 */
    private static final String DIM_OPER = "oper";

    /** 全部维度（用于"留空表示全算"和入参校验）。 */
    private static final List<String> ALL_DIMS =
            Collections.unmodifiableList(Arrays.asList(DIM_CONTENT, DIM_AUDIT, DIM_USER, DIM_OPER));

    /** 统计粒度：本实现只按天出指标。 */
    private static final String PERIOD_DAY = "day";

    // ==================== 指标码（与 02-seed.sql 的种子一字不差） ====================

    private static final String M_ARTICLE_PUBLISH_CNT = "article_publish_cnt";
    private static final String M_ARTICLE_DRAFT_CNT = "article_draft_cnt";
    private static final String M_ARTICLE_AUDIT_CNT = "article_audit_cnt";
    private static final String M_ARTICLE_VIEW_TOTAL = "article_view_total";
    private static final String M_AUDIT_PASS_CNT = "audit_pass_cnt";
    private static final String M_AUDIT_REJECT_CNT = "audit_reject_cnt";
    private static final String M_USER_LOGIN_CNT = "user_login_cnt";
    private static final String M_USER_LOGIN_FAIL_CNT = "user_login_fail_cnt";
    private static final String M_OPER_TOTAL_CNT = "oper_total_cnt";

    // ==================== 业务常量 ====================

    /** 审核结果：1 通过 / 2 驳回（与 cms_article_audit_log.result 的种子值一致）。 */
    private static final int AUDIT_RESULT_PASS = 1;
    private static final int AUDIT_RESULT_REJECT = 2;

    /** 登录结果：1 成功 / 2 失败（与 sys_login_log.login_status 一致）。 */
    private static final int LOGIN_STATUS_SUCCESS = 1;
    private static final int LOGIN_STATUS_FAIL = 2;

    /** 分类分布最多返回多少个分类（按篇数倒序）。防止分类很多时响应被撑大。 */
    private static final int CATEGORY_DIST_LIMIT = 20;

    @Autowired
    private CmsArticleMapper articleMapper;

    @Autowired
    private CmsCategoryMapper categoryMapper;

    @Autowired
    private CmsTagMapper tagMapper;

    @Autowired
    private CmsArticleTagMapper articleTagMapper;

    @Autowired
    private SysReportMapper reportMapper;

    @Autowired
    private ReportStatsMapper reportStatsMapper;

    // ==================== 一、维度清单 ====================

    /**
     * 统计维度清单。
     *
     * <p>四个维度与 {@code 02-seed.sql} 里 {@code sys_report} 的种子分组一致
     * （{@code content} / {@code audit} / {@code user} / {@code oper}），
     * 前端拿 {@link ReportTypeVO#getDim()} 原样回传给 {@code /reports/recalc} 即可。
     *
     * <p>⚠️ {@code implemented} 如实标注：{@code audit} 维度缺一个
     * {@code audit_avg_cost_ms}（审核平均耗时）—— 现有表只记了审核动作发生的时刻
     * （{@code cms_article_audit_log.audit_time}），<b>没有记录"这次审核是什么时候开始的"</b>，
     * 所以算不出耗时，不编造。该维度其余两个指标照常产出，
     * 因此这里仍标 {@code true}，缺哪一项在说明里写明。
     */
    @Override
    public List<ReportTypeVO> listTypes() {
        List<ReportTypeVO> list = new ArrayList<>(4);
        list.add(type(DIM_CONTENT, "内容",
                "文章发布数、草稿数、审核流水量、累计浏览量（不含 audit_avg_cost_ms）",
                Arrays.asList(M_ARTICLE_PUBLISH_CNT, M_ARTICLE_DRAFT_CNT,
                        M_ARTICLE_AUDIT_CNT, M_ARTICLE_VIEW_TOTAL), true));
        list.add(type(DIM_AUDIT, "审核",
                "审核通过与驳回条数；审核平均耗时因缺起始时刻暂不产出",
                Arrays.asList(M_AUDIT_PASS_CNT, M_AUDIT_REJECT_CNT), true));
        list.add(type(DIM_USER, "用户",
                "登录成功与失败次数",
                Arrays.asList(M_USER_LOGIN_CNT, M_USER_LOGIN_FAIL_CNT), true));
        list.add(type(DIM_OPER, "操作",
                "操作日志总量",
                Collections.singletonList(M_OPER_TOTAL_CNT), true));
        return list;
    }

    private ReportTypeVO type(String dim, String name, String description,
                              List<String> metricCodes, boolean implemented) {
        ReportTypeVO vo = new ReportTypeVO();
        vo.setDim(dim);
        vo.setName(name);
        vo.setDescription(description);
        vo.setMetricCodes(metricCodes);
        vo.setImplemented(implemented);
        return vo;
    }

    // ==================== 二、实时概览 ====================

    /**
     * 实时统计。
     *
     * <h3>⚠️ "总数"一律指"未逻辑删除的数据"</h3>
     * <p>{@code selectCount} 走 MP 生成的 SQL，会自动带 {@code deleted = 0}；
     * 手写聚合也都自己写了 {@code deleted = 0}。
     * 所以本接口所有数字都是"当前有效数据"的口径 —— 与列表接口看到的一致。
     * 这一点必须明确，否则"报表说 20 篇、列表只看到 18 篇"会被当成 bug
     * （实际是逻辑删除的口径差）。
     *
     * <h3>⚠️ 为什么分类分布不补齐"0 篇的分类"</h3>
     * <p>{@code GROUP BY} 的语义就是"有才出现"。没被任何文章使用的分类
     * 不会出现在分布里 —— 这不是漏，是"没有数据就没有行"。
     * 补全需要额外查一次分类表做左连接，收益只是"看到几个 0"。
     * 真正需要"每个分类各有多少篇"的场景（分类管理页）走
     * {@code CategoryVO.articleCount}，那里是逐分类给的。
     */
    @Override
    public ReportOverviewVO overview() {
        ReportOverviewVO vo = new ReportOverviewVO();

        // ---- 文章 ----
        vo.setArticleTotal(articleMapper.selectCount(Wrappers.<CmsArticle>lambdaQuery()));
        vo.setArticleStatusDistribution(articleStatusDistribution());

        // ---- 分类 ----
        vo.setCategoryTotal(categoryMapper.selectCount(Wrappers.<CmsCategory>lambdaQuery()));
        List<LabelCountVO> categoryDist = articleMapper.countAllByCategory(CATEGORY_DIST_LIMIT);
        vo.setCategoryDistribution(categoryDist == null ? new ArrayList<>() : categoryDist);

        // ---- 标签 ----
        vo.setTagTotal(tagMapper.selectCount(Wrappers.<CmsTag>lambdaQuery()));
        vo.setArticleTagTotal(articleTagMapper.selectCount(Wrappers.<CmsArticleTag>lambdaQuery()));

        // ⚠️ 这里是"粒度"不是"月份"：与 sys_report.stat_period 的取值对齐（day/week/month）
        vo.setStatPeriod(PERIOD_DAY);
        vo.setStatDate(LocalDate.now());
        vo.setGeneratedAt(LocalDateTime.now());
        return vo;
    }

    /**
     * 文章状态分布：SQL 只给状态码与计数，中文由 Java 补。
     *
     * <p>⚠️ {@code ArticleStatus.ofNullable} 查不到时给"未知状态"而不是抛异常：
     * 库里若有一条 {@code status = 99} 的脏数据，用 {@code ofNullable} 能跳过它、
     * 用 {@code ArticleStatus.of} 会让整个报表 500。
     * <p>这与 {@code ArticleServiceImpl#copyBaseFields} 的处理完全一致 ——
     * 状态中文的兜底口径全项目只有一条。
     */
    private List<StatusCountVO> articleStatusDistribution() {
        List<StatusCountVO> rows = articleMapper.countAllByStatus();
        List<StatusCountVO> list = new ArrayList<>(rows == null ? 0 : rows.size());
        if (rows == null) {
            return list;
        }
        for (StatusCountVO row : rows) {
            ArticleStatus status = ArticleStatus.ofNullable(row.getStatus());
            row.setStatusDesc(status == null ? "未知状态" : status.getDescription());
            list.add(row);
        }
        return list;
    }

    // ==================== 三、重算指标 ====================

    /**
     * 按维度重算指标并写回 {@code sys_report}。
     *
     * <h3>⚠️ 为什么必须"覆盖"而不是"追加"</h3>
     * <p>表上有唯一键 {@code uk_report(stat_dim, stat_period, metric_code, stat_date)}。
     * 同一个四元组只能有一行 —— 追加会直接 1062。
     * 所以写入一律走 {@code SysReportMapper#upsertMetric}（{@code ON DUPLICATE KEY UPDATE}）。
     * 想留历史靠 {@code stat_date} 分日，不靠多插行。
     *
     * <h3>⚠️ 指标值是 {@code BigDecimal}，不是 Long</h3>
     * <p>{@code metric_value} 是 {@code DECIMAL(18,2)}。
     * 用 Long 接会在将来的小数类指标（平均值、比率）上悄悄丢精度，
     * 而且这种丢精度<b>不会报错</b>，只会让报表数字慢慢对不上。
     *
     * <h3>⚠️ 事务</h3>
     * <p>一次重算会写 9 行（四个维度全算时）。半途失败必须整体回滚，
     * 否则会出现"content 维度是今天的、user 维度还是上周的"这种混期数据 ——
     * 看趋势时最难察觉的一类错误。
     *
     * @param statDim 维度；{@code null}/空串 = 四个维度全算
     * @param operatorId 操作人；null → 401
     * @return 本次处理的指标条数（不代表值有变化，值相同也计入）
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int recalculate(String statDim, Long operatorId) {
        if (operatorId == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "请先登录");
        }
        String dim = normalizeDim(statDim);
        if (dim != null && !ALL_DIMS.contains(dim)) {
            throw new BusinessException(ErrorCode.REPORT_TYPE_UNSUPPORTED,
                    "不支持的统计维度：" + statDim
                            + "（支持 content / audit / user / oper，留空表示全算）");
        }

        LocalDate today = LocalDate.now();
        List<SysReport> metrics = new ArrayList<>(9);
        if (dim == null || DIM_CONTENT.equals(dim)) {
            metrics.addAll(contentMetrics(today));
        }
        if (dim == null || DIM_AUDIT.equals(dim)) {
            metrics.addAll(auditMetrics(today));
        }
        if (dim == null || DIM_USER.equals(dim)) {
            metrics.addAll(userMetrics(today));
        }
        if (dim == null || DIM_OPER.equals(dim)) {
            metrics.addAll(operMetrics(today));
        }

        for (SysReport m : metrics) {
            reportMapper.upsertMetric(m.getStatDim(), m.getStatPeriod(), m.getMetricCode(),
                    m.getMetricValue(), m.getStatDate(), operatorId);
        }

        log.info("报表指标重算完成 | 维度={} | 指标数={} | 日期={} | 操作人={}",
                dim == null ? "ALL" : dim, metrics.size(), today, operatorId);
        return metrics.size();
    }

    /** 维度入参归一：去空白 + 转小写；空串视为"全算"（返回 null）。 */
    private String normalizeDim(String statDim) {
        if (statDim == null) {
            return null;
        }
        String s = statDim.trim().toLowerCase(Locale.ROOT);
        return s.isEmpty() ? null : s;
    }

    /**
     * 内容维度指标。
     *
     * <p>⚠️ {@code article_publish_cnt} 统计的是<b>当前处于"已发布"状态</b>的文章数
     * （{@code status = 5}），不是"历史上发布过多少次"。后者需要发布流水表，
     * 现有结构只有状态、没有轨迹。口径写在这里，避免以后有人按名字误解。
     */
    private List<SysReport> contentMetrics(LocalDate date) {
        List<SysReport> list = new ArrayList<>(4);
        list.add(metric(DIM_CONTENT, M_ARTICLE_PUBLISH_CNT,
                reportStatsMapper.countArticleByStatus(ArticleStatus.PUBLISHED.getCode()), date));
        list.add(metric(DIM_CONTENT, M_ARTICLE_DRAFT_CNT,
                reportStatsMapper.countArticleByStatus(ArticleStatus.DRAFT.getCode()), date));
        list.add(metric(DIM_CONTENT, M_ARTICLE_AUDIT_CNT,
                reportStatsMapper.countAuditTotal(), date));
        list.add(metric(DIM_CONTENT, M_ARTICLE_VIEW_TOTAL,
                reportStatsMapper.sumArticleViewCount(), date));
        return list;
    }

    /**
     * 审核维度指标。
     *
     * <p>⚠️ 刻意<b>不产出</b> {@code audit_avg_cost_ms}：算"审核耗时"需要
     * "这次审核从什么时候开始"的时间戳，而 {@code cms_article_audit_log}
     * 只记审核动作<b>发生</b>的时刻（{@code audit_time}）。
     * 拿"文章创建时间 → 审核时间"代替是另一种口径（含作者写稿时间），
     * 混进同一个指标码里就是造假数据。缺就是缺，留给 D 决定要不要补字段。
     */
    private List<SysReport> auditMetrics(LocalDate date) {
        List<SysReport> list = new ArrayList<>(2);
        list.add(metric(DIM_AUDIT, M_AUDIT_PASS_CNT,
                reportStatsMapper.countAuditByResult(AUDIT_RESULT_PASS), date));
        list.add(metric(DIM_AUDIT, M_AUDIT_REJECT_CNT,
                reportStatsMapper.countAuditByResult(AUDIT_RESULT_REJECT), date));
        return list;
    }

    private List<SysReport> userMetrics(LocalDate date) {
        List<SysReport> list = new ArrayList<>(2);
        list.add(metric(DIM_USER, M_USER_LOGIN_CNT,
                reportStatsMapper.countLoginByStatus(LOGIN_STATUS_SUCCESS), date));
        list.add(metric(DIM_USER, M_USER_LOGIN_FAIL_CNT,
                reportStatsMapper.countLoginByStatus(LOGIN_STATUS_FAIL), date));
        return list;
    }

    private List<SysReport> operMetrics(LocalDate date) {
        List<SysReport> list = new ArrayList<>(1);
        list.add(metric(DIM_OPER, M_OPER_TOTAL_CNT, reportStatsMapper.countOperTotal(), date));
        return list;
    }

    /** 组装一个指标行（不落库，交给调用方统一 upsert）。 */
    private SysReport metric(String dim, String code, long value, LocalDate date) {
        SysReport m = new SysReport();
        m.setStatDim(dim);
        m.setStatPeriod(PERIOD_DAY);
        m.setMetricCode(code);
        m.setMetricValue(BigDecimal.valueOf(value));
        m.setStatDate(date);
        return m;
    }
}
