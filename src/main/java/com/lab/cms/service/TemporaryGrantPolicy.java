package com.lab.cms.service;

import com.lab.cms.common.exception.BusinessException;
import com.lab.cms.common.exception.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * 临时授权的时间窗校验（纯规则，无副作用）。
 *
 * <h3>为什么单独抽一个类</h3>
 * <p>"生效/到期时间"这类规则如果散在 Service 里，就很难被单测覆盖——
 * 而它恰恰是最容易写错的地方：时区、跨天、最短/最长限制、start &gt; end、到期瞬间的边界。
 * 抽成纯逻辑后，10 条单测就能把规则钉死，不需要数据库也不需要 Spring。
 *
 * <h3>规则</h3>
 * <ol>
 *   <li>到期时间必填（要永久就给角色，不要给"永久的临时授权"）；</li>
 *   <li>起始时间缺省 = 现在；起始时间不能早于"现在 - 允许的回溯秒数"（防误填历史时间）；</li>
 *   <li>到期时间必须晚于起始时间；</li>
 *   <li>有效期不能短于 {@code auth.grant-min-seconds}（默认 10 秒，避免"批完立刻过期"）；</li>
 *   <li>有效期不能长于 {@code auth.grant-max-days}（默认 90 天，超长应走永久角色申请）。</li>
 * </ol>
 */
@Service
public class TemporaryGrantPolicy {

    /** 允许的最小有效期（秒） */
    @Value("${auth.grant-min-seconds:10}")
    private long minSeconds;

    /** 允许的最大有效期（天） */
    @Value("${auth.grant-max-days:90}")
    private long maxDays;

    /** 允许起始时间回溯的秒数（默认 60 秒，容忍客户端与服务端的时钟偏差） */
    @Value("${auth.grant-clock-skew-seconds:60}")
    private long clockSkewSeconds;

    /**
     * 校验并归一化时间窗。
     *
     * @param startTime 生效时间（null 表示"现在"）
     * @param endTime   到期时间（必填）
     * @param now       当前时间（显式传入，便于单测构造边界）
     * @return 归一化后的 [生效时间, 到期时间]
     * @throws BusinessException 规则不满足时抛 400
     */
    public LocalDateTime[] validate(LocalDateTime startTime, LocalDateTime endTime, LocalDateTime now) {
        if (endTime == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "临时授权必须填写到期时间；若需永久授权，请走「角色申请」");
        }
        LocalDateTime start = startTime == null ? now : startTime;

        if (start.isBefore(now.minusSeconds(clockSkewSeconds))) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "生效时间不能早于当前时间（允许 " + clockSkewSeconds + " 秒时钟偏差）");
        }
        if (!endTime.isAfter(start)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "到期时间必须晚于生效时间");
        }

        long seconds = Duration.between(start, endTime).getSeconds();
        if (seconds < minSeconds) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "有效期不能短于 " + minSeconds + " 秒");
        }
        if (Duration.between(start, endTime).toDays() > maxDays
                && !endTime.isBefore(start.plusDays(maxDays))) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "有效期不能超过 " + maxDays + " 天；更长期限请走「角色申请」");
        }
        return new LocalDateTime[]{start, endTime};
    }

    /** 是否已到期（end 为空 = 永久，永不到期） */
    public boolean isExpired(LocalDateTime endTime, LocalDateTime now) {
        return endTime != null && !endTime.isAfter(now);
    }

    /** 是否已生效（start 为空或 ≤ now） */
    public boolean isEffective(LocalDateTime startTime, LocalDateTime now) {
        return startTime == null || !startTime.isAfter(now);
    }

    /** 剩余秒数（已到期或永久返回 0） */
    public long remainSeconds(LocalDateTime endTime, LocalDateTime now) {
        if (endTime == null || !endTime.isAfter(now)) {
            return 0L;
        }
        return Duration.between(now, endTime).getSeconds();
    }

    /** 策略回显（运维接口/演示用） */
    public long getMinSeconds() {
        return minSeconds;
    }

    public long getMaxDays() {
        return maxDays;
    }
}
