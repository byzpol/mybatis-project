package com.lab.cms.service;

import com.lab.cms.common.exception.BusinessException;
import com.lab.cms.common.exception.ErrorCode;
import com.lab.cms.config.SpringConfig;
import com.lab.cms.vo.LabelCountVO;
import com.lab.cms.vo.ReportOverviewVO;
import com.lab.cms.vo.ReportTypeVO;
import com.lab.cms.vo.StatusCountVO;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 统计报表服务的业务规则测试（真库，事务内回滚）。
 *
 * <h3>本类在合并后被整体重写，原因不是"顺手优化"</h3>
 * <p>合并前它测的是<b>快照式</b>报表：{@code saveSnapshot()} 把概览序列化成 JSON
 * 写进 {@code sys_report.result_json}，并断言 {@code JSON_VALID(result_json) = 1}。
 * <p>合并后 {@code sys_report} 换成<b>指标-值</b>结构，{@code result_json} /
 * {@code report_name} / {@code report_type} / {@code generator_id} / {@code generate_time}
 * <b>五列全部不存在</b>，{@code saveSnapshot} 也不在接口上了。
 * 旧用例连编译都过不了 —— 这不是"测试需要小修"，是被测对象换了语义。
 *
 * <h3>⚠️ 本类重点验证的三个"结构陷阱"</h3>
 * <ol>
 *   <li><b>唯一键 {@code uk_report} 不含 {@code deleted}</b>：
 *       重算必须幂等，第二次调用不能 1062（见 {@link #testRecalculateIsIdempotent}）。</li>
 *   <li><b>被逻辑删除的指标要能被重算救活</b>：
 *       {@code deleted=1} 的行仍占着唯一键，upsert 必须把它复位为 0，
 *       否则"删过一次就再也写不回来"（见 {@link #testRecalculateRevivesLogicallyDeletedRow}）。</li>
 *   <li><b>重算只动今天这一行</b>：
 *       昨天的指标是历史，不能被今天的重算覆盖或删掉
 *       （见 {@link #testRecalculateDoesNotTouchOtherDates}）。</li>
 * </ol>
 *
 * <h3>⚠️ 断言口径</h3>
 * <p>所有期望值都<b>用 SQL 现查</b>，不硬编码 20 / 9 / 10 —— 联调会往库里加数据。
 * "总数"一律指"未逻辑删除的数据"，与列表接口一致。
 */
@RunWith(SpringJUnit4ClassRunner.class)
@ContextConfiguration(classes = SpringConfig.class)
@Transactional
public class ReportServiceRuleTest {

    /** 四个维度码（与 sys_report.stat_dim 原值一致）。 */
    private static final String DIM_CONTENT = "content";
    private static final String DIM_AUDIT = "audit";
    private static final String DIM_USER = "user";
    private static final String DIM_OPER = "oper";

    /** 全量重算应产出的指标条数：content 4 + audit 2 + user 2 + oper 1。 */
    private static final int ALL_METRIC_COUNT = 9;

    /** 只算 content 维度应产出的条数。 */
    private static final int CONTENT_METRIC_COUNT = 4;

    private static final Long OPERATOR_ID = 4L;

    @Autowired
    private ReportService reportService;

    @Autowired
    private DataSource dataSource;

    private JdbcTemplate jdbc;

    private JdbcTemplate jdbc() {
        if (jdbc == null) {
            jdbc = new JdbcTemplate(dataSource);
        }
        return jdbc;
    }

    // ==================== 一、维度清单 ====================

    @Test
    public void testListTypesReturnsFourDimsWithMetricCodes() {
        List<ReportTypeVO> types = reportService.listTypes();
        assertNotNull(types);
        assertEquals("维度清单共 4 项：content / audit / user / oper", 4, types.size());

        List<String> expected = Arrays.asList(DIM_CONTENT, DIM_AUDIT, DIM_USER, DIM_OPER);
        int totalMetrics = 0;
        for (ReportTypeVO t : types) {
            assertTrue("维度码必须是约定值之一，当前=" + t.getDim(), expected.contains(t.getDim()));
            assertNotNull("维度中文名不应为空", t.getName());
            assertNotNull("必须如实标注是否已实现（前端据此置灰）", t.getImplemented());
            assertTrue("四个维度当前都有计算逻辑", Boolean.TRUE.equals(t.getImplemented()));
            assertNotNull("必须返回指标码清单，前端据此动态渲染表格列", t.getMetricCodes());
            assertFalse("指标码清单不应为空", t.getMetricCodes().isEmpty());
            totalMetrics += t.getMetricCodes().size();
        }
        assertEquals("四个维度的指标码合计应为 9 个", ALL_METRIC_COUNT, totalMetrics);
        System.out.println("[报表] 维度清单：4 项 / 指标码合计 " + totalMetrics + " 个");
    }

    @Test
    public void testAuditDimHonestlyOmitsAvgCostMetric() {
        for (ReportTypeVO t : reportService.listTypes()) {
            if (!DIM_AUDIT.equals(t.getDim())) {
                continue;
            }
            // ⚠️ 审核平均耗时需要"审核开始时刻"，现有表只记了动作发生时刻，算不出。
            //    这里把"没有这一项"固定成契约：将来谁想加，必须先补字段，不能凭空造数。
            assertFalse("audit 维度不应包含 audit_avg_cost_ms（无数据源，不编造）",
                    t.getMetricCodes().contains("audit_avg_cost_ms"));
            assertTrue("但通过与驳回两项必须有",
                    t.getMetricCodes().contains("audit_pass_cnt")
                            && t.getMetricCodes().contains("audit_reject_cnt"));
            return;
        }
        fail("维度清单里应有 audit");
    }

    // ==================== 二、实时概览 ====================

    @Test
    public void testOverviewMatchesDatabase() {
        ReportOverviewVO vo = reportService.overview();

        Long dbArticle = jdbc().queryForObject(
                "SELECT COUNT(*) FROM cms_article WHERE deleted = 0", Long.class);
        Long dbCategory = jdbc().queryForObject(
                "SELECT COUNT(*) FROM cms_category WHERE deleted = 0", Long.class);
        Long dbTag = jdbc().queryForObject(
                "SELECT COUNT(*) FROM cms_tag WHERE deleted = 0", Long.class);
        Long dbRelation = jdbc().queryForObject(
                "SELECT COUNT(*) FROM cms_article_tag WHERE deleted = 0", Long.class);

        assertEquals("文章总数应等于未逻辑删除的文章数", dbArticle, vo.getArticleTotal());
        assertEquals("分类总数", dbCategory, vo.getCategoryTotal());
        assertEquals("标签总数", dbTag, vo.getTagTotal());
        assertEquals("文章-标签关联总数", dbRelation, vo.getArticleTagTotal());

        // ⚠️ statPeriod 是"粒度"不是"月份"：合并后与 sys_report.stat_period 同口径
        assertEquals("统计粒度固定 day（不是 yyyy-MM）", "day", vo.getStatPeriod());
        assertEquals("统计日期应为今天", LocalDate.now(), vo.getStatDate());
        assertNotNull("generatedAt 应被填充", vo.getGeneratedAt());

        System.out.println("[报表] 概览与库一致：文章 " + vo.getArticleTotal()
                + "、分类 " + vo.getCategoryTotal()
                + "、标签 " + vo.getTagTotal()
                + "、关联 " + vo.getArticleTagTotal()
                + "，粒度 " + vo.getStatPeriod() + " / " + vo.getStatDate());
    }

    @Test
    public void testArticleStatusDistributionSumsToTotal() {
        ReportOverviewVO vo = reportService.overview();
        List<StatusCountVO> dist = vo.getArticleStatusDistribution();
        assertNotNull(dist);
        assertTrue("应有状态分布行", !dist.isEmpty());

        long sum = 0L;
        for (StatusCountVO row : dist) {
            assertNotNull("状态码不应为空", row.getStatus());
            assertNotNull("计数不应为空", row.getCnt());
            assertTrue("计数应为正（GROUP BY 的语义：没有数据就没有行）", row.getCnt() > 0);
            assertNotNull("状态中文应由 ArticleStatus 补上（脏状态给「未知状态」而不报错）",
                    row.getStatusDesc());
            sum += row.getCnt();
        }
        assertEquals("各状态计数之和必须等于文章总数（否则统计漏了状态）",
                vo.getArticleTotal(), Long.valueOf(sum));
        System.out.println("[报表] 文章状态分布共 " + dist.size() + " 组，合计 " + sum + " = 文章总数");
    }

    /**
     * ⚠️ 本用例顺带验证分类聚合里最容易踩的一处：
     * {@code c.deleted = 0} 必须写在 {@code LEFT JOIN ... ON} 里，
     * <b>不能</b>写在 {@code WHERE} —— 写进 WHERE 会让"分类已被删除"的文章整行被过滤掉，
     * 于是各分类之和小于文章总数。
     */
    @Test
    public void testCategoryDistributionSumsToArticleTotal() {
        ReportOverviewVO vo = reportService.overview();
        List<LabelCountVO> dist = vo.getCategoryDistribution();
        assertNotNull(dist);

        long sum = 0L;
        for (LabelCountVO row : dist) {
            assertNotNull("分类名不应为空（未归类会给「未分类」而不是 null）", row.getLabel());
            assertNotNull(row.getCnt());
            sum += row.getCnt();
        }
        assertEquals("各分类计数之和必须等于文章总数 —— 若小于，说明 deleted 过滤被错放进了 WHERE",
                vo.getArticleTotal(), Long.valueOf(sum));
        System.out.println("[报表] 分类分布共 " + dist.size() + " 组，合计 " + sum + " = 文章总数");
    }

    // ==================== 三、重算指标 ====================

    /**
     * 全量重算写入 9 条指标，且四元组与 {@code stat_period='day'} 都对。
     */
    @Test
    public void testRecalculateWritesAllNineMetricsForToday() {
        int count = reportService.recalculate(null, OPERATOR_ID);
        assertEquals("全量重算应处理 9 条指标", ALL_METRIC_COUNT, count);

        LocalDate today = LocalDate.now();
        Long rows = jdbc().queryForObject(
                "SELECT COUNT(*) FROM sys_report WHERE stat_date = ? AND stat_period = 'day'",
                Long.class, today);
        assertEquals("今天应正好有 9 行指标", Long.valueOf(ALL_METRIC_COUNT), rows);

        // 每个指标码各出现一次（唯一键保证），且都属于约定的四个维度
        List<Map<String, Object>> list = jdbc().queryForList(
                "SELECT stat_dim, metric_code, metric_value FROM sys_report "
                        + "WHERE stat_date = ? ORDER BY stat_dim, metric_code", today);
        for (Map<String, Object> row : list) {
            String dim = (String) row.get("stat_dim");
            assertTrue("维度必须是四个约定值之一，实际=" + dim,
                    Arrays.asList(DIM_CONTENT, DIM_AUDIT, DIM_USER, DIM_OPER).contains(dim));
            assertNotNull("指标码不应为空", row.get("metric_code"));
            assertNotNull("指标值不应为空", row.get("metric_value"));
        }
        System.out.println("[报表] 全量重算写入 " + count + " 条指标（stat_date=" + today + "）");
    }

    /**
     * 核心用例：重算必须幂等。
     *
     * <p>⚠️ 若实现写成"先 insert 再判断"，第二次调用会直接
     * {@code Duplicate entry ... for key 'uk_report'}（1062）。
     * 本用例就是把这个失败方式钉住。
     */
    @Test
    public void testRecalculateIsIdempotent() {
        int first = reportService.recalculate(null, OPERATOR_ID);
        int second = reportService.recalculate(null, OPERATOR_ID);
        assertEquals("第一次处理 9 条", ALL_METRIC_COUNT, first);
        assertEquals("第二次仍处理 9 条（幂等覆盖，不因唯一键失败）", ALL_METRIC_COUNT, second);

        Long rows = jdbc().queryForObject(
                "SELECT COUNT(*) FROM sys_report WHERE stat_date = ? AND stat_period = 'day'",
                Long.class, LocalDate.now());
        assertEquals("两次重算后行数仍为 9，不新增行", Long.valueOf(ALL_METRIC_COUNT), rows);
        System.out.println("[报表] 重算幂等：两次调用后仍为 " + rows + " 行（未触发 1062）");
    }

    /**
     * 指标值必须与直接 SQL 数出来的一致 —— 否则报表就是错的，而且没人会发现。
     */
    @Test
    public void testRecalculateValuesMatchDirectSql() {
        reportService.recalculate(DIM_CONTENT, OPERATOR_ID);
        LocalDate today = LocalDate.now();

        BigDecimal publishCnt = jdbc().queryForObject(
                "SELECT metric_value FROM sys_report "
                        + "WHERE stat_dim='content' AND stat_period='day' "
                        + "AND metric_code='article_publish_cnt' AND stat_date = ?",
                BigDecimal.class, today);
        Long dbPublish = jdbc().queryForObject(
                "SELECT COUNT(*) FROM cms_article WHERE deleted = 0 AND status = 5", Long.class);
        assertEquals("article_publish_cnt 应等于 status=5 的文章数",
                0, dbPublish.compareTo(publishCnt.longValue()));

        BigDecimal viewTotal = jdbc().queryForObject(
                "SELECT metric_value FROM sys_report "
                        + "WHERE stat_dim='content' AND stat_period='day' "
                        + "AND metric_code='article_view_total' AND stat_date = ?",
                BigDecimal.class, today);
        Long dbViews = jdbc().queryForObject(
                "SELECT IFNULL(SUM(view_count),0) FROM cms_article WHERE deleted = 0", Long.class);
        assertEquals("article_view_total 应等于有效文章 view_count 之和",
                0, dbViews.compareTo(viewTotal.longValue()));

        System.out.println("[报表] 指标值与直查一致：发布 " + dbPublish + " 篇、浏览 " + dbViews);
    }

    @Test
    public void testRecalculateSingleDimOnlyWritesThatDim() {
        // ⚠️ 断言的是"本次调用前后其它维度的行数不变"，而不是"其它维度恒为 0"。
        //    原因：测试与真机验收共用同一个 cms_db_v2。验收时手工调过
        //    POST /reports/recalc（四个维度都算过），今天已经有别的维度的行。
        //    写"应为 0"会让用例依赖"库必须是干净的"这个前提 ——
        //    一次手工演示就能把单测打红，而代码其实没问题。
        LocalDate today = LocalDate.now();
        Long othersBefore = jdbc().queryForObject(
                "SELECT COUNT(*) FROM sys_report "
                        + "WHERE stat_dim <> 'content' AND stat_date = ? AND stat_period = 'day'",
                Long.class, today);

        int count = reportService.recalculate(DIM_CONTENT, OPERATOR_ID);
        assertEquals("只算 content 应处理 4 条", CONTENT_METRIC_COUNT, count);

        Long contentRows = jdbc().queryForObject(
                "SELECT COUNT(*) FROM sys_report WHERE stat_dim='content' AND stat_date = ?",
                Long.class, today);
        assertEquals("content 维度 4 行", Long.valueOf(CONTENT_METRIC_COUNT), contentRows);

        Long othersAfter = jdbc().queryForObject(
                "SELECT COUNT(*) FROM sys_report "
                        + "WHERE stat_dim <> 'content' AND stat_date = ? AND stat_period = 'day'",
                Long.class, today);
        assertEquals("其它维度今天的行数不应因本次重算而变化", othersBefore, othersAfter);
        System.out.println("[报表] 单维度重算：只写 content 的 " + count + " 条，其它维度 "
                + othersAfter + " 条未被触碰");
    }

    /**
     * 核心用例：被逻辑删除的指标要能被重算救活。
     *
     * <p>⚠️ {@code uk_report} 不含 {@code deleted}。一旦某行 {@code deleted=1}，
     * 它仍占着唯一键：普通 insert 会 1062，而"只更新 metric_value"的 upsert
     * 会让它永远停在 {@code deleted=1}（查不出来）。
     * 所以 upsert 必须显式把 {@code deleted} 复位为 0。
     */
    @Test
    public void testRecalculateRevivesLogicallyDeletedRow() {
        reportService.recalculate(DIM_OPER, OPERATOR_ID);
        LocalDate today = LocalDate.now();

        // 人为把它逻辑删除（模拟"被清理过"的历史状态）
        int marked = jdbc().update(
                "UPDATE sys_report SET deleted = 1 "
                        + "WHERE stat_dim='oper' AND stat_period='day' "
                        + "AND metric_code='oper_total_cnt' AND stat_date = ?", today);
        assertEquals("应正好标记 1 行", 1, marked);

        reportService.recalculate(DIM_OPER, OPERATOR_ID);

        Integer deleted = jdbc().queryForObject(
                "SELECT deleted FROM sys_report "
                        + "WHERE stat_dim='oper' AND stat_period='day' "
                        + "AND metric_code='oper_total_cnt' AND stat_date = ?",
                Integer.class, today);
        assertEquals("重算后 deleted 必须复位为 0，否则这条指标永远查不出来",
                Integer.valueOf(0), deleted);
        System.out.println("[报表] 逻辑删除的指标已被重算救活（deleted 1 → 0）");
    }

    /**
     * 核心用例：重算只动今天，历史不被覆盖也不被删。
     */
    @Test
    public void testRecalculateDoesNotTouchOtherDates() {
        LocalDate yesterday = LocalDate.now().minusDays(1);
        jdbc().update("INSERT INTO sys_report "
                        + "(stat_dim, stat_period, metric_code, metric_value, stat_date, deleted) "
                        + "VALUES ('content','day','article_publish_cnt', 888.00, ?, 0)",
                yesterday);

        reportService.recalculate(DIM_CONTENT, OPERATOR_ID);

        BigDecimal yesterdayValue = jdbc().queryForObject(
                "SELECT metric_value FROM sys_report "
                        + "WHERE stat_dim='content' AND stat_period='day' "
                        + "AND metric_code='article_publish_cnt' AND stat_date = ?",
                BigDecimal.class, yesterday);
        assertEquals("昨天的指标值不应被今天的重算改动",
                0, new BigDecimal("888.00").compareTo(yesterdayValue));

        Long yesterdayRows = jdbc().queryForObject(
                "SELECT COUNT(*) FROM sys_report WHERE stat_date = ?", Long.class, yesterday);
        assertEquals("昨天的行数不变（不删历史）", Long.valueOf(1), yesterdayRows);
        System.out.println("[报表] 重算未触碰昨日数据（888.00 保留）");
    }

    @Test
    public void testRecalculateRejectsUnknownDim() {
        try {
            reportService.recalculate("unknown_dim", OPERATOR_ID);
            fail("未知维度应报 14001，而不是静默什么都不写");
        } catch (BusinessException e) {
            assertEquals(ErrorCode.REPORT_TYPE_UNSUPPORTED.getCode(), e.getCode());
            System.out.println("[报表] 未知维度被拒：" + e.getMessage());
        }
    }

    @Test
    public void testRecalculateRejectsNullOperator() {
        try {
            reportService.recalculate(DIM_CONTENT, null);
            fail("未登录不应能重算（否则指标里查不出是谁写的）");
        } catch (BusinessException e) {
            assertEquals(ErrorCode.UNAUTHORIZED.getCode(), e.getCode());
        }
    }

    @Test
    public void testRecalculateAcceptsBlankDimAsAll() {
        // 空串/空格应等价于"全算"，而不是被当成未知维度
        assertEquals("空串应按全量处理", ALL_METRIC_COUNT, reportService.recalculate("", OPERATOR_ID));
        assertEquals("全空格也应按全量处理", ALL_METRIC_COUNT, reportService.recalculate("   ", OPERATOR_ID));
        System.out.println("[报表] 空维度 = 全量重算");
    }
}
