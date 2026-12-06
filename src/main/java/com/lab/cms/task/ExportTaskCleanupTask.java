package com.lab.cms.task;

import com.lab.cms.service.ExportTaskService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 导出文件过期清理任务。
 *
 * <h3>为什么必须有它</h3>
 * <p>导出文件落在磁盘上，如果没人清理，一年后服务器上会堆几百个 CSV。
 * 更糟的是：权限变了、数据更敏感了，旧文件还能被下载 —— 这是真实的安全事故来源。
 *
 * <h3>策略</h3>
 * <ul>
 *   <li>任务成功/失败时写入 {@code expire_time = now + export.keep-hours}（默认 24 小时）；</li>
 *   <li>本任务每 30 分钟扫一次到期的任务：删文件 + 置为「已过期」（保留任务记录，便于审计"谁导出过什么"）；</li>
 *   <li>只删文件不删任务行：审计需要知道"某人在某时导出过"，而文件本身是易耗品。</li>
 * </ul>
 *
 * <p>与 {@code GrantExpireTask} 一样，本 Bean 只在 Web 环境启用（{@code SchedulingConfig} 由
 * {@code ServletContainersInitConfig} 注册），单测期间不会去扫磁盘。
 */
@Component
public class ExportTaskCleanupTask {

    private static final Logger log = LoggerFactory.getLogger(ExportTaskCleanupTask.class);

    @Autowired
    private ExportTaskService exportTaskService;

    @Scheduled(
            initialDelayString = "${export.cleanup-initial-delay-ms:60000}",
            fixedDelayString = "${export.cleanup-interval-ms:1800000}")
    public void cleanup() {
        try {
            int count = exportTaskService.cleanupExpired();
            if (count > 0) {
                log.info("定时任务：清理过期导出文件完成，本次 {} 条", count);
            }
        } catch (Exception e) {
            // 定时任务的异常自己兜住，否则只会被调度器静默记录
            log.error("定时任务：清理过期导出文件失败", e);
        }
    }
}
