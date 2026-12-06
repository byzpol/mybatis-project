package com.lab.cms.service;

import com.lab.cms.entity.SysOperLog;
import com.lab.cms.mapper.SysOperLogMapper;
import com.lab.cms.vo.OperLogVO;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.transaction.annotation.Transactional;

import com.lab.cms.config.SpringConfig;

import javax.sql.DataSource;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * 【S26 / 阶段 3-E】审计规则引擎与告警状态机（真库，事务内回滚）。
 *
 * <h3>一、本类钉住的第一个东西是"规则顺序"</h3>
 * <p>D 的原实现把 R6（异常时段，1 级观察项）放在<b>最前面</b>判，理由是"成本最低"。
 * 但 R6 命中后只把日志置为"已匹配"，不进告警池 ——
 * 于是<b>凌晨发生的所有操作都不会再被 R1/R2/R3/R4/R7 判定</b>。
 * 表现是：凌晨的暴力删除、越权、权限变更一个都不告警，
 * 而日志看起来"引擎跑过了"（状态确实从 0 变成了 1）。
 * <p>{@link #testNightDoesNotSwallowSensitiveAlert()} 就是这条的回归用例。
 *
 * <h3>二、本类钉住的第二个东西是"状态推进只能靠前置条件"</h3>
 * <p>认领和闭环都是 {@code UPDATE ... WHERE id = ? AND log_state = ?}。
 * 如果写成"先 select 查状态再 update"，两个人同时点认领可能都成功。
 * {@link #testClaimTwiceOnlyOneSucceeds()} 直接调两次认领来验。
 *
 * <h3>三、时间为什么要造在正午</h3>
 * <p>所有非夜间用例都造 {@code createTime = 今天 12:00}。
 * 若用 {@code LocalDateTime.now()}，在凌晨 0~6 点跑测试时，
 * 每一条都会先命中 R6（若规则顺序被改回去）—— <b>测试会随"什么时候跑"而变红</b>。
 * 这是 P-26（"单测假设库里没有今天的数据"被打红）的同类问题。
 */
@RunWith(SpringJUnit4ClassRunner.class)
@ContextConfiguration(classes = SpringConfig.class)
@Transactional
public class AuditRuleEngineTest {

    /** 白天基准时间：绝不在 00:00~06:00 区间内。 */
    private static final LocalDateTime NOON = LocalDateTime.now()
            .withHour(12).withMinute(0).withSecond(0).withNano(0);

    @Autowired
    private AuditRuleEngine auditRuleEngine;

    @Autowired
    private OperLogAuditService operLogAuditService;

    @Autowired
    private SysOperLogMapper sysOperLogMapper;

    @Autowired
    private DataSource dataSource;

    private JdbcTemplate jdbc;

    private JdbcTemplate jdbc() {
        if (jdbc == null) {
            jdbc = new JdbcTemplate(dataSource);
        }
        return jdbc;
    }

    /** 造一条待判定日志（log_state = 0），返回自增 ID。 */
    private long insertPending(String module, String action, Long userId,
                               String userName, Integer respCode,
                               LocalDateTime createTime) {
        jdbc().update(
                "INSERT INTO sys_oper_log " +
                        "(user_id, user_name, module, action, oper_desc, request_uri, request_method, " +
                        " resp_code, result_status, cost_ms, client_ip, trace_id, log_state, " +
                        " create_time, update_time, deleted) " +
                        "VALUES (?, ?, ?, ?, '测试', '/api/v1/test', 'POST', ?, 1, 10, '127.0.0.1', ?, 0, ?, ?, 0)",
                userId, userName, module, action, respCode,
                UUID.randomUUID().toString().substring(0, 8), createTime, createTime);
        return jdbc().queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private long insertPending(String module, String action) {
        return insertPending(module, action, 99L, "tester-" + UUID.randomUUID().toString().substring(0, 6),
                null, NOON);
    }

    /** 按 ID 取回日志（走 BaseMapper，能看到 judge 之后的状态）。 */
    private SysOperLog load(long id) {
        return sysOperLogMapper.selectById(id);
    }

    // ==================== 一、规则判定 ====================

    /** R7 敏感变更：权限/角色类模块的变更单次即告警，不需要攒次数。 */
    @Test
    public void testSensitiveModuleAlertsImmediately() {
        long id = insertPending("权限管理", "UPDATE");

        assertTrue("敏感模块应进告警池", auditRuleEngine.judge(load(id)));

        SysOperLog after = load(id);
        assertEquals("命中后应为已告警", Integer.valueOf(2), after.getLogState());
        assertEquals("应记 R7", "R7", after.getRuleCode());
        assertEquals("R7 等级为 2", Integer.valueOf(2), after.getAlertLevel());
    }

    /** R1 高频操作：10 分钟内同账号同操作达到阈值（默认 20）。 */
    @Test
    public void testHighFrequencyAlerts() {
        long userId = 880_000L + Math.abs(UUID.randomUUID().getLeastSignificantBits() % 10_000L);
        String user = "freq-" + UUID.randomUUID().toString().substring(0, 6);

        // 先造 19 条"已匹配"的同账号同操作（log_state = 1，不会被当待判定行）
        for (int i = 0; i < 19; i++) {
            jdbc().update(
                    "INSERT INTO sys_oper_log " +
                            "(user_id, user_name, module, action, request_uri, request_method, " +
                            " resp_code, result_status, log_state, create_time, update_time, deleted) " +
                            "VALUES (?, ?, '文章管理', 'UPDATE', '/api/v1/articles', 'PUT', 200, 1, 1, ?, ?, 0)",
                    userId, user, NOON, NOON);
        }
        long id = insertPending("文章管理", "UPDATE", userId, user, null, NOON);

        assertTrue("第 20 次同操作应命中 R1", auditRuleEngine.judge(load(id)));
        SysOperLog after = load(id);
        assertEquals("R1", after.getRuleCode());
        assertEquals(Integer.valueOf(2), after.getAlertLevel());
    }

    /** R3 越权尝试：1 小时内同账号被 403 达到阈值（默认 3）。 */
    @Test
    public void testDeniedAttemptsAlert() {
        long userId = 881_000L + Math.abs(UUID.randomUUID().getLeastSignificantBits() % 10_000L);
        String user = "deny-" + UUID.randomUUID().toString().substring(0, 6);

        for (int i = 0; i < 2; i++) {
            jdbc().update(
                    "INSERT INTO sys_oper_log " +
                            "(user_id, user_name, module, action, request_uri, request_method, " +
                            " resp_code, result_status, log_state, create_time, update_time, deleted) " +
                            "VALUES (?, ?, '用户管理', 'QUERY', '/api/v1/users', 'GET', 403, 0, 1, ?, ?, 0)",
                    userId, user, NOON, NOON);
        }
        long id = insertPending("用户管理", "QUERY", userId, user, 403, NOON);

        assertTrue("第 3 次越权应命中 R3", auditRuleEngine.judge(load(id)));
        assertEquals("R3", load(id).getRuleCode());
    }

    /** R6 异常时段：没有任何告警类规则命中时，凌晨的写操作记为观察项，不进告警池。 */
    @Test
    public void testNightWriteGoesToMatchedOnly() {
        LocalDateTime night = LocalDateTime.now().with(LocalTime.of(2, 30));
        long id = insertPending("报表管理", "UPDATE", 990L,
                "night-" + UUID.randomUUID().toString().substring(0, 6), null, night);

        assertFalse("R6 是观察项，不应进告警池", auditRuleEngine.judge(load(id)));

        SysOperLog after = load(id);
        assertEquals("命中后应为已匹配", Integer.valueOf(1), after.getLogState());
        assertEquals("R6", after.getRuleCode());
        assertEquals("R6 等级为 1", Integer.valueOf(1), after.getAlertLevel());
    }

    /**
     * <b>回归：夜间不能吞掉真正的告警。</b>
     *
     * <p>造一条"凌晨 2:30 发生的权限变更"：
     * <ul>
     *   <li>按 D 的顺序（R6 最先判）→ 命中 R6 → log_state = 1，告警丢失；</li>
     *   <li>按现在的顺序（R6 最后判）→ 命中 R7 → log_state = 2。</li>
     * </ul>
     */
    @Test
    public void testNightDoesNotSwallowSensitiveAlert() {
        LocalDateTime night = LocalDateTime.now().with(LocalTime.of(2, 30));
        long id = insertPending("权限管理", "UPDATE", 991L,
                "nightadmin-" + UUID.randomUUID().toString().substring(0, 6), null, night);

        assertTrue("凌晨的敏感变更仍然必须告警", auditRuleEngine.judge(load(id)));

        SysOperLog after = load(id);
        assertEquals("应命中 R7 而不是 R6", "R7", after.getRuleCode());
        assertEquals("必须进告警池", Integer.valueOf(2), after.getLogState());
    }

    /** 白名单账号：命中规则也只标记已匹配（运维批量操作不该刷屏）。 */
    @Test
    public void testWhitelistedUserNotAlerted() {
        long id = insertPending("权限管理", "UPDATE", 4L, "admin", null, NOON);

        assertFalse("admin 在白名单里，不进告警池", auditRuleEngine.judge(load(id)));

        SysOperLog after = load(id);
        assertEquals(Integer.valueOf(1), after.getLogState());
        assertEquals("规则仍要记下来，便于追溯", "R7", after.getRuleCode());
    }

    /** 没命中任何规则：状态也要从 0 推到 1，否则下一轮扫描会重复处理。 */
    @Test
    public void testNoRuleStillAdvancesState() {
        long id = insertPending("文章管理", "QUERY", 992L,
                "quiet-" + UUID.randomUUID().toString().substring(0, 6), 200, NOON);

        assertFalse(auditRuleEngine.judge(load(id)));

        SysOperLog after = load(id);
        assertEquals("必须离开 0 状态", Integer.valueOf(1), after.getLogState());
        assertEquals("没命中规则时 rule_code 为空", null, after.getRuleCode());
    }

    // ==================== 二、告警状态机 ====================

    /** 完整链路：0 →（judge）2 →（claim）3 →（close）4。 */
    @Test
    public void testClaimThenClose() {
        long id = insertPending("权限管理", "UPDATE");
        auditRuleEngine.judge(load(id));
        assertEquals(Integer.valueOf(2), load(id).getLogState());

        assertTrue("第一次认领应成功", operLogAuditService.claim(id, 3L));
        assertEquals(Integer.valueOf(3), load(id).getLogState());
        assertEquals(Long.valueOf(3L), load(id).getAuditorId());

        assertTrue("已认领后闭环应成功", operLogAuditService.close(id, 3L, "已确认为正常运维操作"));
        SysOperLog closed = load(id);
        assertEquals(Integer.valueOf(4), closed.getLogState());
        assertEquals("已确认为正常运维操作", closed.getAuditResult());
        assertNotNull("闭环要写时间", closed.getCloseTime());
    }

    /** 两个人同时认领：第二次必须失败（状态本身就是锁）。 */
    @Test
    public void testClaimTwiceOnlyOneSucceeds() {
        long id = insertPending("权限管理", "UPDATE");
        auditRuleEngine.judge(load(id));

        assertTrue("A 认领成功", operLogAuditService.claim(id, 3L));
        assertFalse("B 再认领必须失败", operLogAuditService.claim(id, 2L));
        assertEquals("认领人仍是 A", Long.valueOf(3L), load(id).getAuditorId());
    }

    /** 还没告警（log_state = 0）就认领：必须失败，不能跳级。 */
    @Test
    public void testClaimFailsWhenNotAlerted() {
        long id = insertPending("文章管理", "QUERY", 993L,
                "raw-" + UUID.randomUUID().toString().substring(0, 6), 200, NOON);

        assertFalse("未告警的日志不能被认领", operLogAuditService.claim(id, 3L));
        assertEquals(Integer.valueOf(0), load(id).getLogState());
    }

    /** 没认领直接闭环：必须失败。 */
    @Test
    public void testCloseFailsWithoutClaim() {
        long id = insertPending("权限管理", "UPDATE");
        auditRuleEngine.judge(load(id));

        assertFalse("未认领不能直接闭环", operLogAuditService.close(id, 3L, "跳过认领"));
        assertEquals("状态应停在 2", Integer.valueOf(2), load(id).getLogState());
    }

    /** 闭环结论为空：服务层直接拒绝，不写库。 */
    @Test
    public void testCloseRejectsBlankResult() {
        long id = insertPending("权限管理", "UPDATE");
        auditRuleEngine.judge(load(id));
        operLogAuditService.claim(id, 3L);

        assertFalse("空结论不能闭环", operLogAuditService.close(id, 3L, "   "));
        assertEquals(Integer.valueOf(3), load(id).getLogState());
    }

    // ==================== 四、批量扫描 ====================

    /**
     * {@code scanOnce()} 必须把所有待判定行都推离 0 状态，一条不漏。
     *
     * <h3>这条用例同时钉住"id 游标"这个设计</h3>
     * <p>如果扫描用 {@code LIMIT n OFFSET page} 翻页，而扫描过程中又不停把
     * {@code log_state} 从 0 改掉，结果集就在缩小 —— OFFSET 会跳过中间的数据。
     * 本用例造 3 条，用 {@code BATCH_SIZE = 500} 一次能取完，所以它<b>不能</b>
     * 单独证明游标是对的（要造 500 条以上才能压到分页逻辑）。
     * 它证明的是"每一行都被处理了、没有因为判定过程中的状态变化被漏掉"。
     */
    @Test
    public void testScanOnceAdvancesEveryPendingRow() {
        long sensitiveId = insertPending("权限管理", "UPDATE");
        long normalId1 = insertPending("文章管理", "QUERY", 995L,
                "bulk1-" + UUID.randomUUID().toString().substring(0, 6), 200, NOON);
        long normalId2 = insertPending("文章管理", "QUERY", 996L,
                "bulk2-" + UUID.randomUUID().toString().substring(0, 6), 200, NOON);

        int handled = auditRuleEngine.scanOnce();

        assertTrue("至少要处理本用例造的 3 条（库里可能还有别的待判定行）", handled >= 3);

        assertEquals("敏感变更应进告警池", Integer.valueOf(2), load(sensitiveId).getLogState());
        assertEquals("普通查询只算已匹配", Integer.valueOf(1), load(normalId1).getLogState());
        assertEquals("普通查询只算已匹配", Integer.valueOf(1), load(normalId2).getLogState());
    }

    /** 再扫一遍：已判过的行不会被重复处理（返回 0）。 */
    @Test
    public void testScanOnceIsIdempotent() {
        insertPending("权限管理", "UPDATE");

        auditRuleEngine.scanOnce();
        int second = auditRuleEngine.scanOnce();

        assertEquals("第二轮不应再有待判定行", 0, second);
    }

    // ==================== 三、出参脱敏 ====================

    /**
     * 告警列表里 {@code reqParam} 的密码必须被打码。
     *
     * <p>这是安全底线而不是"体验优化"：登录爆破告警的请求参数里就是明文密码，
     * 审计员需要看到"谁在爆破"，不需要看到"被爆破的密码是什么"。
     */
    @Test
    public void testAlertListDesensitizesPassword() {
        long id = insertPending("权限管理", "UPDATE", 994L,
                "brute-" + UUID.randomUUID().toString().substring(0, 6), 200, NOON);
        jdbc().update(
                "UPDATE sys_oper_log SET req_param = ? WHERE id = ?",
                "{\"username\":\"admin\",\"password\":\"123456\",\"remember\":true}", id);
        auditRuleEngine.judge(load(id));

        List<OperLogVO> alerts = operLogAuditService.listAlerts(2, null, 200);

        OperLogVO target = null;
        for (OperLogVO vo : alerts) {
            if (id == vo.getId()) {
                target = vo;
                break;
            }
        }
        assertNotNull("刚告警的那条必须出现在列表里", target);
        assertFalse("明文密码不能出现在出参里",
                target.getRequestParam().contains("123456"));
        assertTrue("用户名要保留，否则审计员无法判断是谁",
                target.getRequestParam().contains("admin"));
    }
}
