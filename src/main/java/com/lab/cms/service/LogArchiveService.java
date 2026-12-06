package com.lab.cms.service;

import com.lab.cms.common.exception.BusinessException;
import com.lab.cms.common.exception.ErrorCode;
import com.lab.cms.mapper.SysOperLogMapper;
import com.lab.cms.vo.LogArchiveVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 操作日志归档：把 {@code sys_oper_log} 里过期的日志搬进 {@code sys_oper_log_history}，
 * 再从主表删除。
 *
 * <h3>为什么日志需要归档</h3>
 * <p>{@code sys_oper_log} 是<b>只增不减</b>的表：每个写操作一行，加上登录、鉴权失败、
 * 报表重算这类系统动作，一天几百行是常态。三个月后分页查询开始变慢，
 * 一年后 {@code COUNT(*)} 要几百毫秒 —— 而这张表被<b>每个列表页的切面</b>写入，
 * 它的写性能下降会拖慢整个系统。
 *
 * <h3>⚠️ 为什么不照抄成员D 的三行实现</h3>
 * <p>D 的 {@code LogArchiveJob} 是：
 * <pre>
 *   INSERT INTO sys_oper_log_history SELECT * FROM sys_oper_log
 *    WHERE create_time &lt; DATE_SUB(CURDATE(), INTERVAL #{months} MONTH)
 *   DELETE FROM sys_oper_log WHERE create_time &lt; ...
 * </pre>
 * 三个问题，每一个都会在生产上出事：
 *
 * <ol>
 *   <li><b>把未闭环的告警搬走了。</b> {@code log_state = 2}（待处理）和
 *       {@code 3}（审计中）的日志也满足"超过 6 个月"，一并被搬进历史表。
 *       结果：一个半年前触发、至今没人处理的告警，从告警列表里<b>消失</b>了，
 *       审计员再也看不到它，而它本该是"最该被处理"的那条。
 *       —— 见 {@code Archivable_Where} 的 {@code log_state IN (0,1,4)}。</li>
 *   <li><b>重复执行会永久失败。</b> 归档表 {@code id} 是主键，
 *       {@code INSERT} 不带 {@code IGNORE}。上月搬到一半失败（DELETE 超时），
 *       本月重跑时第一条就已存在 → {@code Duplicate entry} → 整月失败 → 下月还是失败。
 *       一旦发生，归档功能<b>永久死亡</b>，且只在下月 1 号凌晨 2 点的日志里留一行。</li>
 *   <li><b>{@code SELECT *} 列序耦合。</b> 主表 27 列、历史表 27 列，
 *       当前顺序一致所以能跑。但只要有人给其中一张表加一列（位置不同），
 *       数据就<b>静默串列</b> —— INSERT 不报错，查出来全是错的值。</li>
 * </ol>
 *
 * <h3>本实现的三道闸</h3>
 * <ul>
 *   <li><b>水位线</b>：先取 {@code MAX(id)}，两条语句都用 {@code id <= watermark} 钳住。
 *       否则"先搬后删"之间新插入的、恰好也过期的日志会被删掉但没备份。</li>
 *   <li><b>行数上限</b>：待归档数超过 {@code maxRows} 就<b>中止</b>，不搬不删。
 *       防止参数写错（比如 keepMonths 传成 0）一次把主表清空。</li>
 *   <li><b>keepMonths 下限 1</b>：传 0 或负数直接 400。语义上"保留 0 个月"= 全删，
 *       这不是一个应该被允许的输入。</li>
 * </ul>
 *
 * <h3>已知取舍</h3>
 * <ul>
 *   <li>{@code log_state = 2/3} 的日志<b>永远留在主表</b>。这是有意的：
 *       宁可占空间，也不能让未闭环的告警消失。闭环后（{@code 4}）下次归档自然会带走它。</li>
 *   <li>逻辑删除的行（{@code deleted = 1}）<b>也搬</b>。它们是历史，留着占主表没意义；
 *       所以 {@code Archivable_Where} 写的是 {@code deleted IN (0,1)} 而不是 {@code = 0}。</li>
 *   <li>单事务内搬删。数据量大时（十万级以上）会长时间持锁，
 *       生产环境应改成分批 + 分区交换；课程项目的数据量不构成问题。</li>
 * </ul>
 */
@Service
public class LogArchiveService {

    private static final Logger log = LoggerFactory.getLogger(LogArchiveService.class);

    /** 默认保留月数。 */
    public static final int DEFAULT_KEEP_MONTHS = 6;

    /** {@code keepMonths} 的合法下界：小于它的输入会被拒。 */
    public static final int MIN_KEEP_MONTHS = 1;

    /** {@code keepMonths} 的合法上界（10 年）。再大就没有归档意义了。 */
    public static final int MAX_KEEP_MONTHS = 120;

    /** 默认单次上限。手动端点用这个值。 */
    public static final int DEFAULT_MAX_ROWS = 10000;

    /** 定时任务用的上限：比手动大得多，因为它是无人值守的，不该因为"这个月日志多了点"就不干活。 */
    public static final int SCHEDULED_MAX_ROWS = 500000;

    @Autowired
    private SysOperLogMapper operLogMapper;

    /**
     * 归档入口（手动端点与定时任务共用）。
     *
     * @param keepMonths 保留最近几个月；{@code null} 用默认 6
     * @param maxRows    单次上限；{@code null} 用 {@link #DEFAULT_MAX_ROWS}
     * @throws BusinessException 参数越界（400）或待归档量超上限（409）
     */
    @Transactional(rollbackFor = Exception.class)
    public LogArchiveVO archive(Integer keepMonths, Integer maxRows) {
        long begin = System.currentTimeMillis();

        int months = (keepMonths == null) ? DEFAULT_KEEP_MONTHS : keepMonths;
        int limit = (maxRows == null) ? DEFAULT_MAX_ROWS : maxRows;

        // —— 闸 3：keepMonths 区间。传 0/负数等于"全删"，直接拒 ——
        if (months < MIN_KEEP_MONTHS || months > MAX_KEEP_MONTHS) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "保留月数必须在 " + MIN_KEEP_MONTHS + "~" + MAX_KEEP_MONTHS
                            + " 之间，当前 " + months);
        }
        if (limit < 1) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "单次上限必须为正数，当前 " + limit);
        }

        LocalDateTime cutoff = LocalDateTime.now().minusMonths(months);

        // —— 闸 1：水位线。null 表示主表为空，直接返回 ——
        Long watermark = operLogMapper.selectMaxId();
        if (watermark == null) {
            return LogArchiveVO.empty(months, cutoff, System.currentTimeMillis() - begin);
        }

        // —— 闸 2：先数后搬。超上限就中止，一行都不动 ——
        int pending = operLogMapper.countArchivable(watermark, cutoff);
        if (pending > limit) {
            throw new BusinessException(ErrorCode.CONFLICT,
                    "待归档 " + pending + " 条，超过单次上限 " + limit
                            + " 条，已中止（未搬也未删）。确认无误后调大 maxRows 重试");
        }

        if (pending == 0) {
            LogArchiveVO vo = LogArchiveVO.of(months, cutoff, watermark, 0, 0,
                    operLogMapper.countUnclosedAlerts(), System.currentTimeMillis() - begin);
            vo.setRemainTotal(operLogMapper.selectCount(null));
            return vo;
        }

        int moved = operLogMapper.moveToHistory(watermark, cutoff);
        int deleted = operLogMapper.deleteArchived(watermark, cutoff);

        long cost = System.currentTimeMillis() - begin;
        int unclosed = operLogMapper.countUnclosedAlerts();

        // moved < pending 说明有行在 count 与 move 之间被规则引擎改成了 log_state=2（告警），
        // 于是 INSERT IGNORE 之后又被 DELETE 的条件排除 —— 结果是"历史表有、主表也有"。
        // 这是重复不是丢失，可接受，但要留痕，否则对账时会被当成 bug。
        if (moved != deleted) {
            log.warn("日志归档：搬入 {} 条、删除 {} 条，差 {} 条（多为归档瞬间被判定为告警的行，属正常）",
                    moved, deleted, moved - deleted);
        }
        log.info("日志归档完成 keepMonths={} cutoff={} watermark={} moved={} deleted={} unclosedAlerts={} cost={}ms",
                months, cutoff, watermark, moved, deleted, unclosed, cost);

        LogArchiveVO vo = LogArchiveVO.of(months, cutoff, watermark, moved, deleted, unclosed, cost);
        vo.setRemainTotal(operLogMapper.selectCount(null));
        return vo;
    }
}
