package com.lab.cms.listener;

import com.lab.cms.service.OnlineUserRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.support.WebApplicationContextUtils;

import javax.servlet.http.HttpSessionEvent;
import javax.servlet.http.HttpSessionListener;

/**
 * Session 销毁监听器：把已销毁的会话从在线表里摘掉。
 *
 * <h3>三条触发路径</h3>
 * <ol>
 *   <li>用户主动退出（{@code invalidate()}）</li>
 *   <li>会话超时（默认 30 分钟）</li>
 *   <li>管理员强制下线 / 账号被禁用后批量踢人（同样走 {@code invalidate()}）</li>
 * </ol>
 * 三条路径都会回调本类，所以"在线用户列表"不会残留已失效会话 ——
 * 这也是不额外做定时清理的原因。
 *
 * <h3>⚠️ 为什么不能直接 {@code @Autowired}</h3>
 * <p>HttpSessionListener 由 Servlet 容器（Tomcat）创建并管理，不经过 Spring，
 * 因此拿不到依赖注入。这里通过 {@code ServletContext} 反查 Spring 根容器再取 Bean ——
 * 这是纯 SSM（无 Boot）环境下监听器与 Spring 协作的标准做法。
 */
public class OnlineSessionListener implements HttpSessionListener {

    private static final Logger log = LoggerFactory.getLogger(OnlineSessionListener.class);

    @Override
    public void sessionCreated(HttpSessionEvent se) {
        // 会话创建时还拿不到登录用户（登录成功后才登记），这里不做任何事
    }

    @Override
    public void sessionDestroyed(HttpSessionEvent se) {
        String sessionId = se.getSession().getId();
        try {
            WebApplicationContext context = WebApplicationContextUtils
                    .getWebApplicationContext(se.getSession().getServletContext());
            if (context == null) {
                return;
            }
            OnlineUserRegistry registry = context.getBean(OnlineUserRegistry.class);
            registry.remove(sessionId);
        } catch (Exception e) {
            // 监听器里的异常会被容器吞掉，这里显式记录，避免"在线表残留"变成无头案
            log.warn("清理由在线会话表失败 | sessionId={} | 原因={}", sessionId, e.getMessage());
        }
    }
}
