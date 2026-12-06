package com.lab.cms.vo;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 日志归档结果。
 *
 * <p>{@code moved} 与 {@code deleted} 通常是相等的；不相等时差值的意思是
 * "在数完待归档量之后、真正搬之前，这一批里有几行被规则引擎判定成了告警"——
 * 它们已经进了历史表，但因为不再是 {@code log_state IN (0,1,4)} 而没被删除，
 * 于是主表和历史表各留一份。这是<b>重复</b>不是<b>丢失</b>。
 */
@Getter
@Setter
public class LogArchiveVO {

    /** 本次使用的保留月数。 */
    private Integer keepMonths;

    /** 时间分界线：{@code create_time < cutoff} 的行才可归档。 */
    private LocalDateTime cutoff;

    /** 本次归档的水位线，= 执行瞬间主表的最大 id。 */
    private Long watermark;

    /** 实际搬入历史表的行数。 */
    private Integer moved;

    /** 实际从主表删除的行数。 */
    private Integer deleted;

    /** 主表剩余行数（归档后）。 */
    private Long remainTotal;

    /** 主表里未闭环告警的条数（{@code log_state = 2/3}）。这部分永远不会被归档。 */
    private Integer unclosedAlerts;

    /** 耗时（毫秒）。 */
    private Long costMs;

    /** 主表为空时的结果。 */
    public static LogArchiveVO empty(Integer keepMonths, LocalDateTime cutoff, long costMs) {
        LogArchiveVO vo = new LogArchiveVO();
        vo.setKeepMonths(keepMonths);
        vo.setCutoff(cutoff);
        vo.setWatermark(null);
        vo.setMoved(0);
        vo.setDeleted(0);
        vo.setRemainTotal(0L);
        vo.setUnclosedAlerts(0);
        vo.setCostMs(costMs);
        return vo;
    }

    public static LogArchiveVO of(Integer keepMonths, LocalDateTime cutoff, Long watermark,
                                  int moved, int deleted, int unclosedAlerts, long costMs) {
        LogArchiveVO vo = new LogArchiveVO();
        vo.setKeepMonths(keepMonths);
        vo.setCutoff(cutoff);
        vo.setWatermark(watermark);
        vo.setMoved(moved);
        vo.setDeleted(deleted);
        vo.setUnclosedAlerts(unclosedAlerts);
        vo.setCostMs(costMs);
        return vo;
    }
}
