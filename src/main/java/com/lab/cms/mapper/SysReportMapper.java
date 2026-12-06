package com.lab.cms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lab.cms.entity.SysReport;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 统计指标 Mapper（表 {@code sys_report}）。
 *
 * <p>只做两件事：通用 CRUD（{@link BaseMapper}）+ <b>一条幂等 upsert</b>。
 * 指标本身的"怎么算"不在这里 —— 聚合查询打在业务表上，见
 * {@link ReportStatsMapper}；本接口只负责"把算好的值写进去"。
 *
 * <h3>⚠️ 为什么必须有 upsert，不能只靠 {@code insert}</h3>
 * <p>{@code sys_report} 上有唯一键
 * {@code uk_report(stat_dim, stat_period, metric_code, stat_date)}，
 * 且它<b>不含 {@code deleted}</b>。这意味着同一个四元组只能存在一行：
 * <ul>
 *   <li>直接 {@code insert} 第二次 → {@code Duplicate entry ... for key 'uk_report'}（1062）</li>
 *   <li>先逻辑删除（{@code deleted=1}）再 insert → <b>照样 1062</b>，
 *       因为行还在、唯一键还是占着的</li>
 * </ul>
 * <p>"重算"这个动作天然是重复执行的（今天算一次、下午再算一次），
 * 所以写入必须是 <b>upsert</b>：有则改值、无则插入，并把 {@code deleted} 复位成 0。
 *
 * <h3>⚠️ 语法选择：{@code VALUES (...) AS alias}，不是 {@code VALUES()} 函数</h3>
 * <p>{@code ON DUPLICATE KEY UPDATE col = VALUES(col)} 这种老写法在
 * MySQL 8.0.20 起已被标记 <b>deprecated</b>，9.x 上会持续告警。
 * 这里用 8.0.19+ 引入的行别名写法，已在 <b>MySQL 9.5.0 上实测通过</b>：
 *
 * <pre>
 * INSERT INTO sys_report (...) VALUES (...) AS new_row
 *   ON DUPLICATE KEY UPDATE metric_value = new_row.metric_value, ...
 * </pre>
 *
 * <p>别名 {@code new_row} 不能写成 {@code new}（部分版本对保留字敏感），
 * 也不要用 {@code VALUES}（会和函数名混淆）。
 */
@Mapper
public interface SysReportMapper extends BaseMapper<SysReport> {

    /**
     * 写入或更新一个指标值（幂等）。
     *
     * <p>命中唯一键 {@code uk_report} 时更新
     * {@code metric_value / update_by / update_time}，并把 {@code deleted} 复位为 0 ——
     * 否则"曾经被逻辑删过的指标"重算后依然查不出来。
     *
     * <p>审计字段手工填：{@code create_by/create_time} 只在首次插入时生效
     * （{@code ON DUPLICATE KEY UPDATE} 分支不碰它们），
     * 所以"这一行最早是谁什么时候建的"不会被重算覆盖掉 —— 这是刻意的。
     *
     * @return 受影响行数：插入 1，更新 2，值未变 0
     */
    @Insert("INSERT INTO sys_report "
            + "(stat_dim, stat_period, metric_code, metric_value, stat_date, "
            + " create_by, create_time, update_by, update_time, deleted) "
            + "VALUES (#{statDim}, #{statPeriod}, #{metricCode}, #{metricValue}, #{statDate}, "
            + "        #{operatorId}, NOW(), #{operatorId}, NOW(), 0) AS new_row "
            + "ON DUPLICATE KEY UPDATE "
            + "  metric_value = new_row.metric_value, "
            + "  update_by    = new_row.update_by, "
            + "  update_time  = NOW(), "
            + "  deleted      = 0")
    int upsertMetric(@Param("statDim") String statDim,
                     @Param("statPeriod") String statPeriod,
                     @Param("metricCode") String metricCode,
                     @Param("metricValue") BigDecimal metricValue,
                     @Param("statDate") LocalDate statDate,
                     @Param("operatorId") Long operatorId);
}
