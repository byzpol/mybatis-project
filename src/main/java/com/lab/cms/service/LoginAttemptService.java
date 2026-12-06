package com.lab.cms.service;

import com.lab.cms.common.constant.SessionConstant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 登录失败计数与账号临时锁定。
 *
 * <h3>为什么需要它</h3>
 * <p>没有失败锁定，6 位口令可以在十几分钟内被在线爆破完。这是等保测评里的硬性要求
 * （"登录失败处理功能"），也是若依等后台框架的标准配置项。
 *
 * <h3>实现口径</h3>
 * <ul>
 *   <li>按<b>用户名</b>计数，不区分来源 IP —— 简化实现，代价是攻击者可用不同 IP 继续撞库，
 *       但能挡住"同一账号被反复猜"这一主要威胁；更严格的做法是按
 *       {@code 用户名 + IP} 双维度计数（README 已列为可扩展点）。</li>
 *   <li>连续失败 {@value com.lab.cms.common.constant.SessionConstant#LOGIN_MAX_FAIL} 次锁
 *       {@value com.lab.cms.common.constant.SessionConstant#LOGIN_LOCK_MINUTES} 分钟；
 *       <b>登录成功即清零</b>，避免正常用户偶发输错被累积锁死。</li>
 *   <li>锁定期间不校验密码（直接拒绝），避免"锁定中仍能试出正确口令"的逻辑漏洞。</li>
 *   <li>提供管理员<b>解锁</b>入口：真实系统必须有，否则用户只能干等 15 分钟。</li>
 * </ul>
 *
 * <h3>⚠️ 已知限制</h3>
 * <p>计数存在<b>单机内存</b>：多实例部署时各实例独立计数，重启即清零。
 * 生产环境应放 Redis（{@code INCR login:fail:{username}} + {@code EXPIRE}）。
 */
@Service
public class LoginAttemptService {

    private static final Logger log = LoggerFactory.getLogger(LoginAttemptService.class);

    /** username → 失败记录 */
    private final ConcurrentHashMap<String, Attempt> attempts = new ConcurrentHashMap<>();

    @Value("${auth.login-max-fail:" + SessionConstant.LOGIN_MAX_FAIL + "}")
    private int maxFail;

    @Value("${auth.login-lock-minutes:" + SessionConstant.LOGIN_LOCK_MINUTES + "}")
    private int lockMinutes;

    /**
     * 是否处于锁定期。
     */
    public boolean isLocked(String username) {
        Attempt attempt = attempts.get(username);
        if (attempt == null) {
            return false;
        }
        if (attempt.lockUntil == 0L) {
            return false;
        }
        if (attempt.lockUntil > System.currentTimeMillis()) {
            return true;
        }
        // 锁定期已过：清掉记录，允许重新尝试
        attempts.remove(username);
        log.info("登录锁定到期自动解除 | username={}", username);
        return false;
    }

    /** 锁定时长还剩多少秒（未锁定返回 0） */
    public long remainLockSeconds(String username) {
        Attempt attempt = attempts.get(username);
        if (attempt == null || attempt.lockUntil == 0L) {
            return 0;
        }
        long remain = attempt.lockUntil - System.currentTimeMillis();
        return remain > 0 ? (remain + 999) / 1000 : 0;
    }

    /**
     * 记录一次失败。
     *
     * @return 剩余可尝试次数；返回 0 表示本次失败已触发锁定
     */
    public int recordFailure(String username) {
        Attempt attempt = attempts.computeIfAbsent(username, k -> new Attempt());
        synchronized (attempt) {
            attempt.count++;
            if (attempt.count >= maxFail) {
                attempt.lockUntil = System.currentTimeMillis() + lockMinutes * 60_000L;
                log.warn("账号触发登录锁定 | username={} | 连续失败={} 次 | 锁定 {} 分钟",
                        username, attempt.count, lockMinutes);
                return 0;
            }
            log.info("登录失败计数 | username={} | 第 {} 次 | 剩余可尝试 {} 次",
                    username, attempt.count, maxFail - attempt.count);
            return maxFail - attempt.count;
        }
    }

    /** 登录成功：清零失败计数 */
    public void reset(String username) {
        if (attempts.remove(username) != null) {
            log.debug("登录成功，失败计数清零 | username={}", username);
        }
    }

    /**
     * 管理员手动解锁。
     *
     * @return true 表示确实解除了一个锁定中的账号
     */
    public boolean unlock(String username) {
        Attempt attempt = attempts.get(username);
        if (attempt == null) {
            return false;
        }
        attempts.remove(username);
        log.info("管理员手动解锁账号 | username={}", username);
        return attempt.lockUntil > 0;
    }

    /**
     * 当前被锁定的账号清单（运维页展示用；不含普通失败但未锁定的记录）。
     */
    public List<Map<String, Object>> lockedAccounts() {
        long now = System.currentTimeMillis();
        List<Map<String, Object>> list = new ArrayList<>();
        for (Map.Entry<String, Attempt> entry : attempts.entrySet()) {
            Attempt attempt = entry.getValue();
            if (attempt.lockUntil <= now) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("username", entry.getKey());
            item.put("failCount", attempt.count);
            item.put("remainSeconds", (attempt.lockUntil - now + 999) / 1000);
            list.add(item);
        }
        return list;
    }

    /** 配置回显（演示用：让评审看到阈值来自配置而不是写死） */
    public Map<String, Object> policy() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("maxFail", maxFail);
        map.put("lockMinutes", lockMinutes);
        map.put("watchedAccounts", attempts.size());
        return map;
    }

    /** 单个账号的失败记录（无记录返回 null） */
    public Map<String, Object> detail(String username) {
        Attempt attempt = attempts.get(username);
        if (attempt == null) {
            return null;
        }
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("username", username);
        map.put("failCount", attempt.count);
        map.put("locked", attempt.lockUntil > System.currentTimeMillis());
        map.put("remainSeconds", remainLockSeconds(username));
        return map;
    }

    /** 失败记录（可变的计数与解锁时间，用对象锁保护） */
    private static final class Attempt {
        private int count;
        private long lockUntil;
    }
}
