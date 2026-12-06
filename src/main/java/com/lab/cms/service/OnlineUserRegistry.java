package com.lab.cms.service;

import com.lab.cms.common.constant.LoginUser;
import com.lab.cms.common.constant.SessionConstant;
import com.lab.cms.vo.OnlineUserVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.servlet.http.HttpSession;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 在线会话登记表（"谁在线"与"强制下线"的落地）。
 *
 * <h3>为什么需要它</h3>
 * <p>Session 机制下，"用户已登录"这个状态只存在于容器内部，
 * 管理员看不到、也踢不掉。常见后果有两个：
 * <ol>
 *   <li>禁用某个账号后，对方只要不退出就能继续操作（拦截器不会每请求查库）；</li>
 *   <li>回收权限后，若对方的权限来自缓存且已失效，请求会被拦 —— 但"踢下线"才是最干净的处置。</li>
 * </ol>
 *
 * <h3>为什么存 {@link HttpSession} 引用而不是只存 sessionId</h3>
 * <p>踢下线必须调用 {@code session.invalidate()}，而 {@code HttpSession} 无法由 id 反查。
 * 因此这里同时持有引用：entry 在 {@code sessionDestroyed} 时被移除，
 * 不会造成 Session 对象泄漏（移除后容器可正常回收）。
 *
 * <h3>⚠️ 已知限制</h3>
 * <p>登记表在单机内存里。多实例部署时需要集中存储（Redis + Pub/Sub 广播踢人指令），
 * 否则只能踢掉本实例上的会话。
 */
@Service
public class OnlineUserRegistry {

    private static final Logger log = LoggerFactory.getLogger(OnlineUserRegistry.class);

    /** sessionId → 会话条目 */
    private final ConcurrentHashMap<String, SessionEntry> sessions = new ConcurrentHashMap<>();

    /**
     * 登录成功后登记会话。
     *
     * @param session   新建的 HttpSession
     * @param user      登录用户
     * @param loginIp   登录 IP
     * @param deptName  部门名（展示用，登录时已查过一次，避免列表再查 N 次）
     */
    public void register(HttpSession session, LoginUser user, String loginIp, String deptName) {
        if (session == null || user == null) {
            return;
        }
        if (sessions.size() >= SessionConstant.ONLINE_USER_MAX) {
            log.warn("在线会话登记表已达上限 {}，忽略本次登记（sessionId={}）",
                    SessionConstant.ONLINE_USER_MAX, session.getId());
            return;
        }
        OnlineUserVO vo = new OnlineUserVO();
        vo.setSessionId(session.getId());
        vo.setUserId(user.getUserId());
        vo.setUsername(user.getUsername());
        vo.setNickname(user.getNickname());
        vo.setDeptName(deptName);
        vo.setLoginIp(loginIp);
        vo.setLoginTime(LocalDateTime.now());
        vo.setLastAccessTime(LocalDateTime.now());
        sessions.put(session.getId(), new SessionEntry(vo, session));
        log.info("在线会话登记 | user={}(id={}) | sessionId={} | ip={} | 当前在线 {} 个",
                user.getUsername(), user.getUserId(), session.getId(), loginIp, sessions.size());
    }

    /** 会话销毁时移除（由 HttpSessionListener 调用） */
    public void remove(String sessionId) {
        if (sessionId == null) {
            return;
        }
        SessionEntry removed = sessions.remove(sessionId);
        if (removed != null) {
            log.debug("在线会话移除 | sessionId={} | user={}", sessionId, removed.vo.getUsername());
        }
    }

    /** 每次请求刷新最后活跃时间（拦截器调用；不存在则忽略） */
    public void touch(String sessionId) {
        SessionEntry entry = sessions.get(sessionId);
        if (entry != null) {
            entry.vo.setLastAccessTime(LocalDateTime.now());
        }
    }

    /**
     * 在线用户列表（按登录时间倒序）。
     *
     * @param currentSessionId 当前请求的 sessionId，用于标记"自己"
     */
    public List<OnlineUserVO> list(String currentSessionId) {
        List<OnlineUserVO> list = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();
        for (SessionEntry entry : sessions.values()) {
            OnlineUserVO vo = entry.vo;
            vo.setCurrent(vo.getSessionId().equals(currentSessionId));
            vo.setOnlineMinutes(vo.getLoginTime() == null ? 0L
                    : Math.max(0L, Duration.between(vo.getLoginTime(), now).toMinutes()));
            list.add(vo);
        }
        list.sort(Comparator.comparing(OnlineUserVO::getLoginTime,
                Comparator.nullsLast(Comparator.reverseOrder())));
        return list;
    }

    /**
     * 强制下线（踢人）。
     *
     * @return true 表示确实下线了一个在线会话
     */
    public boolean kick(String sessionId) {
        SessionEntry entry = sessions.get(sessionId);
        if (entry == null) {
            return false;
        }
        String username = entry.vo.getUsername();
        try {
            entry.session.invalidate();
        } catch (IllegalStateException e) {
            // 会话可能已被容器销毁，属正常情况：登记表清掉即可
            log.debug("会话已失效，跳过 invalidate | sessionId={}", sessionId);
        } finally {
            sessions.remove(sessionId);
        }
        log.info("强制下线 | user={} | sessionId={}", username, sessionId);
        return true;
    }

    /**
     * 踢掉某个用户的全部会话（禁用账号、删除账号、回收权限时调用）。
     *
     * @return 下线的会话数
     */
    public int kickByUserId(Long userId) {
        if (userId == null) {
            return 0;
        }
        int count = 0;
        for (Map.Entry<String, SessionEntry> entry : new ArrayList<>(sessions.entrySet())) {
            if (userId.equals(entry.getValue().vo.getUserId())) {
                if (kick(entry.getKey())) {
                    count++;
                }
            }
        }
        if (count > 0) {
            log.info("按用户强制下线 | userId={} | 下线会话 {} 个", userId, count);
        }
        return count;
    }

    /** 当前在线会话数 */
    public int size() {
        return sessions.size();
    }

    /** 会话条目：VO + 容器会话引用 */
    private static final class SessionEntry {
        private final OnlineUserVO vo;
        private final HttpSession session;

        private SessionEntry(OnlineUserVO vo, HttpSession session) {
            this.vo = vo;
            this.session = session;
        }
    }
}
