package com.lab.cms.common.result;

import com.lab.cms.common.result.PageQuery;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 导出/查询用的时间范围参数（可选）。
 *
 * <p>单独抽出来是因为"日志查询""导出"等多个接口都要时间范围，
 * 每次都写三个参数（begin/end/是否包含当天）容易前后不一致。
 * 这里统一口径：<b>左闭右开</b> {@code begin <= t < end}，
 * 避免"当天的最后一秒算不算"这种边界争议。
 */
public class TimeRange implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 开始时间（含）；为空表示不限 */
    private LocalDateTime beginTime;

    /** 结束时间（不含）；为空表示不限 */
    private LocalDateTime endTime;

    public LocalDateTime getBeginTime() {
        return beginTime;
    }

    public void setBeginTime(LocalDateTime beginTime) {
        this.beginTime = beginTime;
    }

    public LocalDateTime getEndTime() {
        return endTime;
    }

    public void setEndTime(LocalDateTime endTime) {
        this.endTime = endTime;
    }

    /** 空对象（既不限开始也不限结束） */
    public static TimeRange empty() {
        return new TimeRange();
    }

    /** 供 PageQuery 子类复用：把自身当时间范围用 */
    public static TimeRange of(LocalDateTime begin, LocalDateTime end) {
        TimeRange range = new TimeRange();
        range.setBeginTime(begin);
        range.setEndTime(end);
        return range;
    }

    /** 兼容旧代码的占位（避免误用 PageQuery 作为时间参数） */
    public static TimeRange from(PageQuery ignore) {
        return empty();
    }
}
