package com.lab.cms.service;

import com.lab.cms.common.exception.BusinessException;
import com.lab.cms.config.SpringConfig;
import com.lab.cms.vo.LogArchiveVO;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 【S25】日志归档的业务规则测试（真库，事务内回滚）。
 *
 * <h3>这组用例防的是什么</h3>
 * <p>归档是本项目唯一会<b>真的 DELETE 业务数据</b>的功能，而且它在凌晨 2 点无人值守地跑。
 * 它出错的形态有三种，每一种都不会报错、只会在某天被人发现：
 *
 * <ol>
 *   <li><b>把未闭环的告警搬走了。</b> 半年前触发、至今没人处理的告警，
 *       超过 6 个月 → 被搬进历史表 → 从告警列表消失。
 *       审计员再也看不到它，而它本该是"最该被处理"的那条。
 *       用例 {@link #testKeepsPendingAlerts()} / {@link #testKeepsAuditingAlerts()}。</li>
 *   <li><b>重复执行永久失败。</b> 上月搬到一半失败，本月重跑 → {@code Duplicate entry}
 *       → 整月失败 → 下月还是失败。归档功能从此死亡，只在下月 1 号留一行 ERROR。
 *       用例 {@link #testRerunIsIdempotent()}。</li>
 *   <li><b>参数写错一次清空主表。</b> {@code keepMonths=0} 的语义是"全部搬走"。
 *       用例 {@link #testRejectsNonPositiveKeepMonths()} /
 *       {@link #testAbortsWhenPendingExceedsLimit()}。</li>
 * </ol>
 *
 * <h3>⚠️ 为什么用 {@code @Transactional} 而不是造完自己删</h3>
 * <p>本类每条用例都在事务里跑，结束自动回滚。这很重要 ——
 * 归档会 DELETE，如果不用事务，测试会真的删掉库里的历史日志，
 * 而"库里有几条日志"本身又是别的用例的断言前提（L-08 那类污染）。
 * <p>成立的前提：{@code LogArchiveService.archive} 的 {@code @Transactional}
 * 是默认传播 REQUIRED，会加入测试事务而不是新建。若改成 {@code REQUIRES_NEW}，本类立即失效。
 *
 * <h3>⚠️ 造数据为什么用 JdbcTemplate 而不是 Mapper</h3>
 * <p>{@code SysOperLogMapper.insert} 走 MP，会填默认值、也会被 {@code @TableLogic} 影响，
 * 而本类需要精确控制 {@code create_time}（必须是"很久以前"）、{@code log_state}、
 * 甚至 {@code deleted}。直接 INSERT 是唯一能百分百控制这三个值的办法。
 *
 * <h3>⚠️ 为什么断言 {@code moved == deleted}</h3>
 * <p>正常情况下搬多少删多少。若不等，说明在 count 与 move 之间有条目被规则引擎
 * 改成了 {@code log_state=2} —— 那是重复不是丢失，但在"没有规则引擎在跑"的测试环境里
 * 出现不等就是 bug。所以测试里断言相等。
 */
@RunWith(SpringJUnit4ClassRunner.class)
@ContextConfiguration(classes = SpringConfig.class)
@Transactional
public class LogArchiveServiceTest {

    /** 造数据用的"很久以前"，一定早于任何合理的 cutoff。 */
    private static final String ANCIENT = "2020-01-01 10:00:00";

    /** 造数据用的"刚才"，一定晚于任何 cutoff。 */
    private static final String NOW = "2026-11-29 12:00:00";

    @Autowired
    private LogArchiveService logArchiveService;

    /**
     * 造数据用。
     *
     * <p>⚠️ 不注入 {@code JdbcTemplate} Bean：{@code SpringConfig} 里没有它
     * （{@code AuditRuleConfigService} 是自己 {@code new} 的）。
     * 注入 {@code DataSource} 后自己造一个，与 {@code CategoryServiceRuleTest} 的做法一致。
     */
    @Autowired
    private DataSource dataSource;

    private JdbcTemplate jdbcTemplate;

    @Before
    public void setUpJdbc() {
        this.jdbcTemplate = new JdbcTemplate(dataSource);
    }

    // ------------------------------------------------------------------
    // 参数校验：三条"拒绝"用例
    // ------------------------------------------------------------------

    @Test
    public void testRejectsNonPositiveKeepMonths() {
        // keepMonths = 0 的语义是"保留 0 个月"= 全部搬走。
        // 这不是一个应该被接受的输入 —— 系统不该提供"一键清空日志"的能力。
        assertRejected(0, 100, "保留月数");
        assertRejected(-1, 100, "保留月数");
    }

    @Test
    public void testRejectsTooLargeKeepMonths() {
        // 上界 120 个月（10 年）。再大就没有归档意义了，多半是参数传错。
        assertRejected(121, 100, "保留月数");
    }

    @Test
    public void testRejectsNonPositiveMaxRows() {
        assertRejected(6, 0, "单次上限");
        assertRejected(6, -5, "单次上限");
    }

    // ------------------------------------------------------------------
    // 核心 1：未闭环的告警不能被搬走
    // ------------------------------------------------------------------

    @Test
    public void testKeepsPendingAlerts() {
        long id = insert("待处理告警", 2, ANCIENT, 0);

        LogArchiveVO vo = logArchiveService.archive(6, 100000);

        assertEquals("待处理告警绝不能进历史表", 0, countHistoryById(id));
        assertEquals("待处理告警必须还在主表", 1, countMainById(id));
        assertTrue("未闭环告警数应被如实报出", vo.getUnclosedAlerts() >= 1);
    }

    @Test
    public void testKeepsAuditingAlerts() {
        long id = insert("审计中告警", 3, ANCIENT, 0);

        logArchiveService.archive(6, 100000);

        assertEquals("审计中的告警绝不能进历史表", 0, countHistoryById(id));
        assertEquals("审计中的告警必须还在主表", 1, countMainById(id));
    }

    @Test
    public void testMovesClosedAlerts() {
        // 已闭环（4）的处理完就没价值了，该归档 —— 与 2/3 形成对照，
        // 证明"不搬"不是把所有告警都不搬，而是只留未闭环的。
        long id = insert("已闭环告警", 4, ANCIENT, 0);

        logArchiveService.archive(6, 100000);

        assertEquals("已闭环的告警应该被归档", 1, countHistoryById(id));
        assertEquals("已闭环的告警不该留在主表", 0, countMainById(id));
    }

    // ------------------------------------------------------------------
    // 核心 2：正常归档搬该搬的、不碰不该搬的
    // ------------------------------------------------------------------

    @Test
    public void testMovesOnlyExpiredAndReportsCounts() {
        long old = insert("很旧的日志", 0, ANCIENT, 0);
        long fresh = insert("刚才的日志", 0, NOW, 0);

        LogArchiveVO vo = logArchiveService.archive(6, 100000);

        assertEquals("过期日志应进历史表", 1, countHistoryById(old));
        assertEquals("过期日志应从主表消失", 0, countMainById(old));
        assertEquals("未过期日志不该被动", 1, countMainById(fresh));
        assertEquals("未过期日志不该进历史表", 0, countHistoryById(fresh));

        assertEquals("搬与删的条数必须一致", vo.getMoved(), vo.getDeleted());
        assertNotNull("水位线应被报出", vo.getWatermark());
        assertNotNull("cutoff 应被报出", vo.getCutoff());
        assertTrue("cutoff 应早于现在", vo.getCutoff().isBefore(LocalDateTime.now()));
    }

    @Test
    public void testMovesLogicallyDeletedRows() {
        // deleted = 1 的行是历史，留在主表占空间毫无意义。
        // 所以归档条件是 deleted IN (0,1)，不是 deleted = 0 —— 这是刻意与
        // 项目里"手写 SQL 必须写 deleted = 0"的惯例相反的一处，注释在 XML 里。
        long id = insert("逻辑删除的旧日志", 0, ANCIENT, 1);

        logArchiveService.archive(6, 100000);

        assertEquals("逻辑删除的旧行也应被归档", 1, countHistoryById(id));
        assertEquals("逻辑删除的旧行应从主表消失", 0, countRawMainById(id));
    }

    // ------------------------------------------------------------------
    // 核心 3：幂等与上限
    // ------------------------------------------------------------------

    @Test
    public void testRerunIsIdempotent() {
        long id = insert("旧日志", 0, ANCIENT, 0);

        logArchiveService.archive(6, 100000);
        // 第二次跑：主表已经没这条了，不该报错、不该重复插入
        LogArchiveVO second = logArchiveService.archive(6, 100000);

        assertEquals("第二次不应再搬任何东西", 0, second.getMoved().intValue());
        assertEquals("历史表里只能有一份", 1, countHistoryById(id));
    }

    @Test
    public void testAbortsWhenPendingExceedsLimit() {
        // 插 2 条、上限给 1 条 —— 必须中止，而不是"搬够 1 条再说"。
        insert("超限用旧日志-1", 0, ANCIENT, 0);
        insert("超限用旧日志-2", 0, ANCIENT, 0);

        try {
            logArchiveService.archive(6, 1);
            fail("待归档量超过上限时应中止（当前 pending=2 > maxRows=1）");
        } catch (BusinessException e) {
            assertTrue("应是超上限的提示，实际：" + e.getMessage(),
                    e.getMessage().contains("超过单次上限"));
            assertTrue("消息里应带上实际条数，便于判断该调多大：" + e.getMessage(),
                    e.getMessage().contains("待归档"));
        }
    }

    @Test
    public void testAbortsWithoutTouchingData() {
        // 与上一条的区别：这条断言"中止时一行都没动"。
        // 如果实现是"先搬够 maxRows 条再报错"，数据就已经变了 —— 那比不搬更糟，
        // 因为调用方以为失败了、数据其实动了。
        long id1 = insert("中止验证用旧日志-1", 0, ANCIENT, 0);
        long id2 = insert("中止验证用旧日志-2", 0, ANCIENT, 0);

        try {
            logArchiveService.archive(6, 1);
            fail("应中止");
        } catch (BusinessException expected) {
            // 忽略
        }

        assertEquals("中止时主表不该被动（第 1 条）", 1, countMainById(id1));
        assertEquals("中止时主表不该被动（第 2 条）", 1, countMainById(id2));
        assertEquals("中止时历史表不该有任何一条", 0, countHistoryById(id1));
        assertEquals("中止时历史表不该有任何一条", 0, countHistoryById(id2));
    }

    // ------------------------------------------------------------------
    // 边界：空表
    // ------------------------------------------------------------------

    @Test
    public void testEmptyTableIsSafe() {
        // 把主表清空（在事务里，会回滚），再归档 —— 不该 NPE。
        jdbcTemplate.update("DELETE FROM sys_oper_log");

        LogArchiveVO vo = logArchiveService.archive(6, 100000);

        assertEquals(0, vo.getMoved().intValue());
        assertEquals(0, vo.getDeleted().intValue());
        assertNull("空表没有水位线", vo.getWatermark());
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    /**
     * 造一条操作日志。
     *
     * @param desc      只用于区分场景，写进 {@code oper_desc}
     * @param logState  0 未判定 / 1 已匹配 / 2 待处理告警 / 3 审计中 / 4 已闭环
     * @param createTime 精确控制，因为归档条件就是按它算的
     * @param deleted   0 正常 / 1 逻辑删除
     */
    private long insert(String desc, int logState, String createTime, int deleted) {
        jdbcTemplate.update(
                "INSERT INTO sys_oper_log "
                        + "(user_id, user_name, module, action, oper_desc, request_uri, request_method, "
                        + " result_status, log_state, create_time, update_time, deleted) "
                        + "VALUES (4, '系统管理员', '归档测试', 'OTHER', ?, '/test/archive', 'POST', 1, ?, ?, ?, ?)",
                desc, logState, createTime, createTime, deleted);
        Long id = jdbcTemplate.queryForObject("SELECT MAX(id) FROM sys_oper_log", Long.class);
        assertNotNull(id);
        return id;
    }

    /** 主表里这条还在吗（**不**考虑 deleted，因为要能查到逻辑删除的行）。 */
    private int countRawMainById(long id) {
        Integer n = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_oper_log WHERE id = ?", Integer.class, id);
        return n == null ? 0 : n;
    }

    /** 主表里这条"可见"吗（deleted = 0）。 */
    private int countMainById(long id) {
        Integer n = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_oper_log WHERE id = ? AND deleted = 0", Integer.class, id);
        return n == null ? 0 : n;
    }

    /** 历史表里有这条吗。 */
    private int countHistoryById(long id) {
        Integer n = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_oper_log_history WHERE id = ?", Integer.class, id);
        return n == null ? 0 : n;
    }

    private void assertRejected(Integer keepMonths, Integer maxRows, String keyword) {
        try {
            logArchiveService.archive(keepMonths, maxRows);
            fail("应被拒绝：keepMonths=" + keepMonths + " maxRows=" + maxRows);
        } catch (BusinessException e) {
            assertTrue("错误消息应提到「" + keyword + "」，实际：" + e.getMessage(),
                    e.getMessage().contains(keyword));
        }
    }

    /** 未使用但保留：需要看全表分布时临时打开。 */
    @SuppressWarnings("unused")
    private List<Map<String, Object>> dumpStates() {
        return jdbcTemplate.queryForList(
                "SELECT log_state, COUNT(*) cnt FROM sys_oper_log GROUP BY log_state ORDER BY log_state");
    }
}
