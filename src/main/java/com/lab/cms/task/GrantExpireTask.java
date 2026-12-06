package com.lab.cms.task;

import com.lab.cms.service.GrantExpireService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 临时授权到期回收定时任务。
 *
 * <h3>调度参数（都可配置）</h3>
 * <ul>
 *   <li>{@code auth.grant-expire-initial-delay-ms}：启动后延迟多久开始第一次扫描（默认 30 秒），
 *       避免与应用启动抢资源；</li>
 *   <li>{@code auth.grant-expire-scan-ms}：扫描周期（默认 60 秒）。
 *       到期回收最多晚一个周期，对"试用期权限"完全够用。</li>
 * </ul>
 *
 * <h3>为什么用 fixedDelay 而不是 cron</h3>
 * <p>{@code fixedDelay} 保证"上一次跑完再等 60 秒"，不会因为某次回收慢而堆积任务；
 * cron 表达式在清理量大时可能重叠执行。回收是幂等的（删不到就返回 0），
 * 但没必要制造并发。
 *
 * <h3>⚠️ 本 Bean 只在 Web 环境注册</h3>
 * <p>{@code SchedulingConfig}（{@code @EnableScheduling}）只由 {@code ServletContainersInitConfig} 加载，
 * 单测期间调度不会启动（详见该配置类注释）。手动触发入口：
 * {@code POST /api/v1/system/grants/expire}。
 */
@Component
public class GrantExpireTask {

    private static final Logger log = LoggerFactory.getLogger(GrantExpireTask.class);

    @Autowired
    private GrantExpireService grantExpireService;

    @Scheduled(
            initialDelayString = "${auth.grant-expire-initial-delay-ms:30000}",
            fixedDelayString = "${auth.grant-expire-scan-ms:60000}")
    public void scanAndExpire() {
        try {
            int count = grantExpireService.expireDue();
            if (count > 0) {
                log.info("定时任务：临时授权到期回收完成，本次回收 {} 条", count);
            } else {
                log.debug("定时任务：没有到期的临时授权");
            }
        } catch (Exception e) {
            // 定时任务里的异常必须自己兜住：抛出去只会被调度器记录，且不影响下一次执行，
            // 但会让人误以为任务"没跑"。
            log.error("定时任务：临时授权到期回收失败", e);
        }
    }
}
