package com.lab.cms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lab.cms.entity.SysOperLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 操作日志 Mapper。
 *
 * <p>三条查询（{@code LogServiceImpl} 的分页、登录日志、统计）走 MP 的 {@code Wrapper}，
 * 不需要写 SQL。本接口的 9 个方法只为<b>审计规则引擎</b>服务 —— 它们是"聚合"和"状态推进"，
 * Wrapper 表达不了（要么是 {@code GROUP BY}，要么是"带前置条件的 UPDATE"）。
 *
 * <h3>⚠️ 手写 XML 必须自己写 {@code deleted = 0}</h3>
 * <p>{@code @TableLogic} 只对 {@code BaseMapper} 生成的方法生效。
 * 这是本项目第 3 次踩这个坑（P-08 / P-16 / P-30），所以不再逐处解释，见 XML 里的注释。
 *
 * <h3>⚠️ {@code selectPending} 为什么用 id 游标而不是页码</h3>
 * <p>规则引擎一边扫一边把 {@code log_state} 从 0 改成 1 或 2。
 * 也就是说<b>结果集在扫描过程中持续变小</b>。
 * 这时用 {@code LIMIT n OFFSET page*n} 翻页必然漏数据：
 * 第 1 页取走 500 条并全部改掉状态后，原来的第 501 条变成了新的第 1 条，
 * 而 {@code OFFSET 500} 直接跳到第 501 条 → 中间 500 条永远不会被判定。
 * <p>D 的原实现就是 {@code LIMIT #{pageSize} OFFSET #{page}}，
 * 而且 {@code page} 传的还是页码（1、2、3）而不是行偏移，等于每次只跳过 1、2、3 行。
 * <p>改用 {@code id > lastId ORDER BY id LIMIT n}：id 单调递增，已处理的行不会回来，
 * 游标只会向前。这个模式下"结果集变小"不再是问题。
 */
@Mapper
public interface SysOperLogMapper extends BaseMapper<SysOperLog> {

    /**
     * 取一批待判定的日志（{@code log_state = 0}），按 id 升序，用游标翻页。
     *
     * @param lastId 上一次返回的最大 id；首批传 0
     * @param limit  本批条数
     */
    List<SysOperLog> selectPending(@Param("lastId") Long lastId, @Param("limit") int limit);

    /**
     * 命中观察项或白名单：只标记"已匹配"，不进告警池。
     *
     * <p>带 {@code log_state = 0} 前置条件 —— 同一条日志被并发判定时只有一次生效。
     */
    int markMatched(@Param("id") Long id,
                    @Param("ruleCode") String ruleCode,
                    @Param("level") Integer level);

    /** 命中告警类规则：置为已告警并记录等级。同样带状态前置条件。 */
    int markAlert(@Param("id") Long id,
                  @Param("ruleCode") String ruleCode,
                  @Param("level") Integer level);

    /**
     * 同一账号在时间窗内某类操作的次数。
     *
     * @param action 传 {@code null} 时不限操作类型（用于 R2「所有删除类操作之和」）
     */
    int countByUserAndAction(@Param("userId") Long userId,
                             @Param("action") String action,
                             @Param("begin") LocalDateTime begin,
                             @Param("end") LocalDateTime end);

    /** 同一账号在时间窗内被权限拦截（{@code resp_code = 403}）的次数。 */
    int countDenied(@Param("userId") Long userId,
                    @Param("begin") LocalDateTime begin,
                    @Param("end") LocalDateTime end);

    /** 告警列表：{@code log_state >= state}，可选按告警等级过滤，按时间倒序。 */
    List<SysOperLog> selectAlerts(@Param("state") Integer state,
                                  @Param("level") Integer level,
                                  @Param("limit") Integer limit);

    /**
     * 认领：状态从 2（已告警）推进到 3（审计中）。
     *
     * <p>返回 0 表示"已被别人认领"或"状态不允许认领" —— 调用方据此返回 409，
     * <b>不需要分布式锁</b>：状态本身就是锁。
     */
    int claim(@Param("id") Long id, @Param("auditorId") Long auditorId);

    /** 闭环：写入结论与闭环时间，状态从 3 推进到 4。 */
    int close(@Param("id") Long id,
              @Param("auditorId") Long auditorId,
              @Param("result") String result);

    /** 归档未完成告警数等统计用：按 log_state 分组计数。 */
    List<java.util.Map<String, Object>> countByState();

    // ==================== 日志归档（阶段 3-G） ====================

    /**
     * 当前主表的最大 id，作为本次归档的<b>水位线</b>。
     *
     * <h3>为什么需要水位线</h3>
     * <p>归档是"先搬后删"两条语句。这中间如果有新日志插入且恰好满足归档条件，
     * 就会出现"搬走的是 A 集合、删掉的是 A∪B 集合" —— <b>B 被删了但没备份</b>。
     * <p>用 {@code id <= watermark} 钳住两条语句的范围：水位线以上的行永远是新的，
     * 两条语句面对的就是同一个集合，中间插入多少都不影响。
     */
    Long selectMaxId();

    /**
     * 待归档行数（用于"超过上限就中止"的前置检查）。
     *
     * <p>条件必须与 {@link #moveToHistory} / {@link #deleteArchived} 完全一致，
     * 否则"检查通过、执行时超量"。
     */
    int countArchivable(@Param("watermark") Long watermark, @Param("cutoff") LocalDateTime cutoff);

    /**
     * 搬入归档表。{@code INSERT IGNORE} —— 归档表 id 是主键，
     * 重复执行（上月搬到一半失败了）不会报 Duplicate entry，也不会重复插入。
     *
     * <p>⚠️ <b>只搬 {@code log_state IN (0,1,4)}</b>：未判定 / 已匹配 / 已闭环。
     * {@code 2}（待处理告警）和 {@code 3}（审计中）<b>永远不搬</b> ——
     * 一个半年前产生、至今没人处理的告警，如果被归档任务悄悄搬走，
     * 就从告警列表里消失了，审计员再也看不到它。
     *
     * @return 实际插入行数（不含被 IGNORE 的）
     */
    int moveToHistory(@Param("watermark") Long watermark, @Param("cutoff") LocalDateTime cutoff);

    /**
     * 搬完后从主表删除，条件与 {@link #moveToHistory} 逐字一致。
     *
     * @return 实际删除行数
     */
    int deleteArchived(@Param("watermark") Long watermark, @Param("cutoff") LocalDateTime cutoff);

    /** 主表里 {@code log_state IN (2,3)} 的条数 —— 这部分永远不会被归档，用于展示"压在主表的量"。 */
    int countUnclosedAlerts();
}
