package com.lab.cms.config;

import org.springframework.web.filter.CharacterEncodingFilter;
import org.springframework.web.servlet.support.AbstractAnnotationConfigDispatcherServletInitializer;

import javax.servlet.Filter;

/**
 * Web 容器初始化（替代 web.xml）。
 *
 * <p>Servlet 3.0+ 容器（Tomcat 9）启动时通过 SPI 自动发现本类，建立双容器结构。
 *
 * <h3>⚠️ 覆写 {@code createDispatcherServlet} 的原因</h3>
 * <p>SpringMVC 的 {@code throwExceptionIfNoHandlerFound} 默认是 {@code false}，
 * 此时访问不存在的路径会拿到 Tomcat 的 HTML 错误页，而不是项目统一的 JSON 404。
 * 而这个属性<b>不会从 Servlet init-param 读取</b>，
 * 唯一正确的做法就是在创建 DispatcherServlet 时直接调 setter —— 也就是覆写本方法。
 */
public class ServletContainersInitConfig extends AbstractAnnotationConfigDispatcherServletInitializer {

    @Override
    protected Class<?>[] getRootConfigClasses() {
        return new Class<?>[]{SpringConfig.class, SchedulingConfig.class};
    }

    @Override
    protected Class<?>[] getServletConfigClasses() {
        return new Class<?>[]{SpringMvcConfig.class};
    }

    @Override
    protected String[] getServletMappings() {
        return new String[]{"/"};
    }

    /**
     * UTF-8 编码过滤器：同时强制请求与响应编码。
     * <p>数据库连接串已带 characterEncoding=utf8，响应由 Jackson 保证；
     * 但请求体的解码由容器按请求头决定，不加这个过滤器中文可能变问号。
     */
    @Override
    protected Filter[] getServletFilters() {
        CharacterEncodingFilter encodingFilter = new CharacterEncodingFilter();
        encodingFilter.setEncoding("UTF-8");
        encodingFilter.setForceEncoding(true);
        // traceId 要尽早设置（后面的所有日志都能带上），因此放在编码过滤器之后、业务之前
        return new Filter[]{encodingFilter, new com.lab.cms.filter.TraceIdFilter()};
    }

    @Override
    protected org.springframework.web.servlet.FrameworkServlet createDispatcherServlet(
            org.springframework.web.context.WebApplicationContext servletAppContext) {
        org.springframework.web.servlet.DispatcherServlet dispatcherServlet =
                new org.springframework.web.servlet.DispatcherServlet(servletAppContext);
        // 让"找不到 Handler"走异常通道，交给 GlobalExceptionHandler 统一包装成 JSON
        dispatcherServlet.setThrowExceptionIfNoHandlerFound(true);
        return dispatcherServlet;
    }

    /**
     * 注册 Session 监听器（在线用户表靠它在会话销毁时摘记录）。
     *
     * <h3>为什么必须覆写 onStartup 而不是声明 Bean</h3>
     * <p>{@code HttpSessionListener} 是 <b>Servlet 容器</b>的组件，由 Tomcat 创建与回调，
     * 不经过 Spring 容器。声明成 {@code @Component} 不会被容器识别；
     * 必须通过 {@code ServletContext.addListener} 或 web.xml 注册。
     * 本工程无 web.xml，因此在这里显式登记。
     *
     * <p>顺序上先调 {@code super.onStartup(...)}（建立 Spring 容器），
     * 再注册监听器 —— 监听器内部要靠 {@code ServletContext} 反查 Spring 容器取 Bean，
     * 这样能保证回调发生时容器已就绪。
     */
    @Override
    public void onStartup(javax.servlet.ServletContext servletContext) throws javax.servlet.ServletException {
        super.onStartup(servletContext);
        servletContext.addListener(com.lab.cms.listener.OnlineSessionListener.class);
    }
}
