package com.lab.cms.task;

import com.lab.cms.common.exception.BusinessException;
import com.lab.cms.service.LogArchiveService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 日志归档定时任务：每月 1 日凌晨 2 点，把过期操作日志搬进历史表。
 *
 * <h3>为什么是每月、不是每天</h3>
 * <p>归档的边界是"6 个月前"，按天跑只是把同一件事做 30 次、29 次什么都不做。
 * 每月一次足够，也让"某月没跑成"这件事在下个月自然被补上（条件是按时间点算的，
 * 不是按"上次跑到哪"算的）。
 *
 * <h3>为什么是凌晨 2 点</h3>
 * <p>归档要 DELETE 主表，会持锁。选在业务最低谷，即使慢也不影响人。
 *
 * <h3>⚠️ 这个类只做三件事</h3>
 * <p>读配置、调 service、兜异常。所有判断（水位线、上限、状态过滤）都在
 * {@link LogArchiveService} 里 —— 定时任务里写业务逻辑，测试就没法覆盖，
 * 因为 {@code @Scheduled} 方法不会在单测里被调度器调用。
 *
 * <h3>⚠️ 异常必须自己兜住</h3>
 * <p>{@code @Scheduled} 方法抛出的异常不会传到任何 HTTP 响应，
 * 只会被 {@code TaskUtils.LoggingErrorHandler} 记一行 —— 如果这里不兜，
 * "归档连续 12 个月失败"这件事只会在日志里散落 12 行 ERROR，没有人会去数。
 */
@Component
public class LogArchiveTask {

    private static final Logger log = LoggerFactory.getLogger(LogArchiveTask.class);

    @Autowired
    private LogArchiveService logArchiveService;

    @Autowired
    private org.springframework.core.env.Environment environment;

    /**
     * 每月 1 日 02:00:00 执行。
     *
     * <p>cron 可配：{@code log.archive.cron}，默认 {@code 0 0 2 1 * ?}。
     * 保留月数可配：{@code log.archive.keep-months}，默认 6。
     */
    @Scheduled(cron = "${log.archive.cron:0 0 2 1 * ?}")
    public void archive() {
        try {
            logArchiveService.archive(
                    integerProperty("log.archive.keep-months", LogArchiveService.DEFAULT_KEEP_MONTHS),
                    LogArchiveService.SCHEDULED_MAX_ROWS);
        } catch (BusinessException e) {
            // 待归档量超上限属于"数据比预期多"，不是故障。记 warn，等下个月。
            // 但如果一直超，说明上限该调了 —— 所以带上具体条数。
            log.warn("定时任务：日志归档被跳过 —— {}", e.getMessage());
        } catch (Exception e) {
            log.error("定时任务：日志归档失败，下月将自动重试", e);
        }
    }

    /** 读一个整数配置，读不到或格式不对就用默认值。 */
    private int integerProperty(String key, int defaultValue) {
        String raw = environment.getProperty(key);
        if (raw == null || raw.trim().isEmpty()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            log.warn("配置 {} = 「{}」不是整数，改用默认值 {}", key, raw, defaultValue);
            return defaultValue;
        }
    }
}
