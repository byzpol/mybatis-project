package com.lab.cms.service;

import com.lab.cms.common.enums.OperType;
import com.lab.cms.entity.SysOperLog;
import com.lab.cms.mapper.SysLoginLogMapper;
import com.lab.cms.mapper.SysOperLogMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 审计规则引擎：把 {@code sys_oper_log} 里"刚写进来还没判定"的行，判成
 * <b>正常 / 已匹配（观察项）/ 已告警</b> 三种状态。
 *
 * <h3>一、它在链路里的位置</h3>
 * <pre>
 *   业务请求 → WebLogAspect 写 sys_oper_log（log_state = 0）
 *            → 本引擎扫描（每 5 分钟）→ log_state = 1（正常/观察）或 2（告警）
 *            → 人工在 /audit/alert 认领（2 → 3）→ 写结论闭环（3 → 4）
 * </pre>
 * <p>写日志和判日志是<b>两个独立进程动作</b>，这是有意的：
 * 判定要查库做聚合（"这个账号 10 分钟内第几次删除"），放在请求线程里会拖慢接口。
 *
 * <h3>二、已实现 6 条，未实现 3 条（如实记录，不假装）</h3>
 * <table border="1">
 *   <tr><th>编号</th><th>规则</th><th>等级</th><th>状态</th></tr>
 *   <tr><td>R1</td><td>高频操作：10 分钟内同账号同操作 ≥ 阈值</td><td>2</td><td>✅ 已实现</td></tr>
 *   <tr><td>R2</td><td>高频删除：1 小时内同账号删除 ≥ 阈值</td><td>3</td><td>✅ 已实现</td></tr>
 *   <tr><td>R3</td><td>越权尝试：1 小时内同账号被 403 ≥ 阈值</td><td>3</td><td>✅ 已实现</td></tr>
 *   <tr><td>R4</td><td>登录爆破：10 分钟内同账号登录失败 ≥ 阈值</td><td>3</td><td>✅ 已实现</td></tr>
 *   <tr><td>R5</td><td>异地登录</td><td>2</td><td>❌ 未实现：需要 IP 归属地库（离线库或第三方 API），本工程没有</td></tr>
 *   <tr><td>R6</td><td>异常时段：凌晨时段的写操作</td><td>1</td><td>✅ 已实现</td></tr>
 *   <tr><td>R7</td><td>敏感变更：权限/角色/授权的变更</td><td>2</td><td>✅ 已实现</td></tr>
 *   <tr><td>R8</td><td>大批量导出</td><td>2</td><td>❌ 未实现：需要按 {@code sys_export_task} 的行数与业务基线比对，基线值没有依据</td></tr>
 *   <tr><td>R9</td><td>日志断流</td><td>3</td><td>❌ 未实现：需要"某模块应该多久产一条日志"的基线，本工程没有该基线</td></tr>
 * </table>
 * <p><b>为什么不硬写 R5/R8/R9</b>：这三条要么缺数据源，要么缺"什么算异常"的判据。
 * 硬写出来只能是"看着像实现了"——比如 R8 随便定个"导出超过 1000 行"，那不是审计规则，
 * 是编的数字。宁可空着并写清楚原因，也不要留一条永远不触发或永远触发的规则。
 *
 * <h3>三、为什么"命中即止"（短路）</h3>
 * <p>一条日志只记一个 {@code rule_code}。若允许一条日志同时命中多条规则，
 * 就要改成一对多表（或者字段里存逗号串），而告警池按规则统计时会重复计数。
 * 短路的顺序是<b>按判定成本从低到高</b>：不查库的（R6、R7）在前，查库的在后。
 *
 * <h3>四、引擎自己出错不能拦住业务的日志</h3>
 * <p>{@link #judge} 整个方法被 try/catch 包住。判定失败的那条日志会停在
 * {@code log_state = 0}，下一轮扫描（id 游标不会跳过它，因为游标只前进到本批最大 id）
 * —— 严格说<b>同一批里出错的会被跳过直到下一轮从更大的 id 开始</b>，
 * 也就是说它会被永久跳过。这是已知的取舍：宁可漏判一条，不要让扫描任务整体挂掉。
 * 要补判就手工把 {@code log_state} 改回 0。
 */
@Service
public class AuditRuleEngine {

    private static final Logger log = LoggerFactory.getLogger(AuditRuleEngine.class);

    /** 每批取多少条。500 条约 1 次查询 + 每条的 1~3 次聚合查询，控制在秒级。 */
    private static final int BATCH_SIZE = 500;

    /** 敏感模块：这些模块的变更单次即告警，不需要达到次数阈值。 */
    private static final Set<String> SENSITIVE_MODULES = new HashSet<>(Arrays.asList(
            "权限管理", "角色管理", "角色授权", "临时授权"));

    @Autowired
    private SysOperLogMapper operLogMapper;

    @Autowired
    private SysLoginLogMapper loginLogMapper;

    @Autowired
    private AuditRuleConfigService ruleConfig;

    /**
     * 定时扫描入口。
     *
     * <p>{@code audit.scheduler.enabled} 默认 {@code false}：
     * 单元测试环境里跑定时任务会让结果依赖"什么时候跑的"，无法复现。
     * 生产在 {@code db.properties} 里显式打开。
     *
     * <p>⚠️ 开关判断放在这里，<b>不放在 {@link #scanOnce()}</b> ——
     * 手工触发端点（{@code POST /audit/scan}）必须能在开关关闭时也能跑，
     * 否则"运维想手动扫一次"就被配置挡住了。
     */
    @Scheduled(cron = "${audit.scheduler.cron:0 0/5 * * * ?}")
    public void scan() {
        if (!ruleConfig.isSchedulerEnabled()) {
            return;
        }
        scanOnce();
    }

    /**
     * 扫一遍所有待判定日志，返回处理条数（含"正常"和"告警"）。
     *
     * <p>供定时任务和手工触发端点共用。可重复调用：已经判过的行
     * （{@code log_state != 0}）不会再被取到。
     */
    public int scanOnce() {
        long begin = System.currentTimeMillis();
        int total = 0;
        int alerts = 0;
        long lastId = 0L;
        while (true) {
            List<SysOperLog> batch = operLogMapper.selectPending(lastId, BATCH_SIZE);
            if (batch == null || batch.isEmpty()) {
                break;
            }
            for (SysOperLog entity : batch) {
                if (judge(entity)) {
                    alerts++;
                }
                lastId = entity.getId();
                total++;
            }
            if (batch.size() < BATCH_SIZE) {
                break;
            }
        }
        if (total > 0) {
            log.info("审计扫描完成 judged={} alerts={} cost={}ms",
                    total, alerts, System.currentTimeMillis() - begin);
        }
        return total;
    }

    /**
     * 判定单条日志，命中就落库。
     *
     * @return {@code true} 表示进了告警池（2），{@code false} 表示正常或只算观察项（1）
     */
    public boolean judge(SysOperLog entity) {
        try {
            String rule = match(entity);
            if (rule == null) {
                // 没命中任何规则：也要把状态从 0 推到 1，否则下一轮还会扫到它
                operLogMapper.markMatched(entity.getId(), null, null);
                return false;
            }
            int level = AuditRuleConfigService.levelOf(rule);
            boolean white = isWhite(entity.getUserName());

            // 白名单账号 或 1 级观察项：不进告警池
            if (white || level == 1) {
                operLogMapper.markMatched(entity.getId(), rule, level);
                return false;
            }
            operLogMapper.markAlert(entity.getId(), rule, level);
            return true;
        } catch (Exception e) {
            // 引擎自己的问题不能冒泡到业务；这条会停在 log_state = 0，见类注释第四节
            log.error("审计规则判定异常 id={} uri={}", entity.getId(), entity.getRequestUri(), e);
            return false;
        }
    }

    /** 规则匹配。按"告警类在前、观察项在后"短路，详见下方说明。 */
    private String match(SysOperLog entity) {
        LocalDateTime time = entity.getCreateTime();

        // ---- R7 敏感变更：不查库 ----
        if (ruleConfig.isEnabled("sensitive") && SENSITIVE_MODULES.contains(entity.getModule())) {
            return "R7";
        }

        // ---- R2 高频删除：查库 ----
        if (ruleConfig.isEnabled("highDelete")
                && OperType.DELETE.name().equals(entity.getAction())) {
            int cnt = operLogMapper.countByUserAndAction(
                    entity.getUserId(), OperType.DELETE.name(),
                    time.minusHours(1), time.plusSeconds(1));
            if (cnt >= ruleConfig.getInt("highDelete.threshold", 15)) {
                return "R2";
            }
        }

        // ---- R3 越权尝试：查库 ----
        if (ruleConfig.isEnabled("deny") && Integer.valueOf(403).equals(entity.getRespCode())) {
            int cnt = operLogMapper.countDenied(
                    entity.getUserId(), time.minusHours(1), time.plusSeconds(1));
            if (cnt >= ruleConfig.getInt("deny.threshold", 3)) {
                return "R3";
            }
        }

        // ---- R4 登录爆破：查登录日志表 ----
        if (ruleConfig.isEnabled("loginBrute")
                && OperType.LOGIN.name().equals(entity.getAction())) {
            Long fails = loginLogMapper.countRecentFailures(
                    entity.getUserName(), time.minusMinutes(10));
            if (fails != null
                    && fails >= ruleConfig.getInt("loginBrute.threshold", 5)) {
                return "R4";
            }
        }

        // ---- R1 高频操作：查库 ----
        if (ruleConfig.isEnabled("highFreq")) {
            int cnt = operLogMapper.countByUserAndAction(
                    entity.getUserId(), entity.getAction(),
                    time.minusMinutes(10), time.plusSeconds(1));
            if (cnt >= ruleConfig.getInt("highFreq.threshold", 20)) {
                return "R1";
            }
        }

        // ---- R6 异常时段：不查库，但【必须放在最后】 ----
        //
        // ⚠️ 这一条的位置是本轮修的一个真 bug：D 的原实现把 R6 放在最前面，
        // 理由是"成本最低"。但 R6 是 1 级观察项，命中后只置 log_state = 1，
        // 于是凌晨发生的【所有】操作都变成"已匹配"，R1/R2/R3/R4/R7 永远轮不到判。
        // 表现是：凌晨的暴力删除、越权、敏感变更全部不告警，而且日志看起来"引擎跑过了"。
        //
        // 正确口径是：先判所有会告警的规则，全都不命中，再把"凌晨"作为观察项记录。
        // 代价是凌晨批量操作要白跑几次聚合查询 —— 正确性优先于这点开销。
        if (ruleConfig.isEnabled("night") && inNight(time)) {
            return "R6";
        }
        return null;
    }

    /**
     * 时间是否落在夜间时段。
     *
     * <p>支持"跨零点"配置（如 22:00 ~ 06:00）：起点晚于终点时，判断条件要改成"或"。
     * 这个边界很容易写错 —— 直接写 {@code after(begin) && before(end)} 在跨零点时恒为 false，
     * 也就是"设了夜间规则但从来不触发"，且不报错。
     */
    private boolean inNight(LocalDateTime time) {
        if (time == null) {
            return false;
        }
        LocalTime begin = LocalTime.parse(ruleConfig.getString("night.begin", "00:00"));
        LocalTime end = LocalTime.parse(ruleConfig.getString("night.end", "06:00"));
        LocalTime now = time.toLocalTime();
        return begin.isBefore(end)
                ? now.isAfter(begin) && now.isBefore(end)
                : now.isAfter(begin) || now.isBefore(end);
    }

    /** 白名单账号命中规则后只标记已匹配，不告警（运维自己批量操作不该刷屏）。 */
    private boolean isWhite(String userName) {
        if (userName == null) {
            return false;
        }
        String raw = ruleConfig.getString("whitelist", "admin");
        for (String one : raw.split(",")) {
            if (one.trim().equals(userName)) {
                return true;
            }
        }
        return false;
    }
}
