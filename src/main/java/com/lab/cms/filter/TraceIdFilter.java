package com.lab.cms.filter;

import org.slf4j.MDC;

import javax.servlet.Filter;
import javax.servlet.FilterChain;
import javax.servlet.FilterConfig;
import javax.servlet.ServletException;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;

/**
 * 请求链路 ID 过滤器：给每个请求一个 {@code traceId}，贯穿日志与响应。
 *
 * <h3>为什么需要它</h3>
 * <p>排查线上问题时，最痛苦的是"日志里这几行到底属于同一次请求吗"。
 * 一次请求可能打 20 行日志（SQL、鉴权、业务、异常），并发几十个请求时日志是交错的。
 * 有了 traceId，{@code grep traceId} 一条命令就能把整条链路捞出来。
 *
 * <h3>实现要点</h3>
 * <ul>
 *   <li>用 {@link MDC} 把 traceId 放进日志上下文，logback pattern 里 {@code %X{traceId}} 输出；</li>
 *   <li>同时写进响应头 {@code X-Trace-Id} —— 前端报错时把 header 贴给你，就能定位到那一次请求；</li>
 *   <li>客户端已带 {@code X-Trace-Id}（网关透传）时复用它，避免链路断在应用边界；</li>
 *   <li><b>必须在 finally 里 {@code MDC.clear()}</b>：Tomcat 线程复用，
 *       不清会把上一个请求的 traceId 带进下一个请求（和 DataScope 的 ThreadLocal 是同一类坑）。</li>
 * </ul>
 *
 * <h3>⚠️ 为什么不用 UUID 之外的东西</h3>
 * <p>课程项目单机部署，UUID 足够；生产环境常用"网关生成的 64 位十六进制"，
 * 但本质都是"一次请求一个不重复串"，替换成本极低。
 */
public class TraceIdFilter implements Filter {

    /** 日志 MDC 的 key（与 logback.xml 的 %X{traceId} 对应） */
    public static final String MDC_KEY = "traceId";

    /** 请求/响应头名 */
    public static final String HEADER = "X-Trace-Id";

    @Override
    public void init(FilterConfig filterConfig) {
        // 无需初始化
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        String traceId = null;
        try {
            if (request instanceof javax.servlet.http.HttpServletRequest) {
                traceId = ((javax.servlet.http.HttpServletRequest) request).getHeader(HEADER);
            }
            if (traceId == null || traceId.trim().isEmpty()) {
                traceId = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
            }
            MDC.put(MDC_KEY, traceId);
            if (response instanceof HttpServletResponse) {
                ((HttpServletResponse) response).setHeader(HEADER, traceId);
            }
            chain.doFilter(request, response);
        } finally {
            // 线程复用：不清会串到下一个请求
            MDC.remove(MDC_KEY);
        }
    }

    @Override
    public void destroy() {
        // 无需清理
    }
}
