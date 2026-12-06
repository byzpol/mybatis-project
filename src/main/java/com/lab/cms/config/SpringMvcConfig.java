package com.lab.cms.config;

import com.lab.cms.aspect.WebLogAspect;
import com.lab.cms.aspect.PermissionAspect;
import com.lab.cms.aspect.RepeatSubmitAspect;
import com.lab.cms.controller.page.PageExceptionAdvice;
import com.lab.cms.interceptor.LoginInterceptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.format.FormatterRegistry;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.stereotype.Controller;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.ViewResolverRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/**
 * SpringMVC 子容器配置（Web 层）。
 *
 * <h3>三件必须做的事</h3>
 * <ol>
 *   <li><b>注册 Jackson 转换器到索引 0</b>：SpringMVC 按顺序取第一个能写的转换器，
 *       默认列表里已有 Jackson，只是 add 到末尾不会生效 ——
 *       时间会继续输出成 {@code [2026,10,8,...]} 数组。</li>
 *   <li><b>注册 {@code @CurrentUser} 参数解析器到索引 0</b>：让 Session 里的登录用户
 *       直接注入 Controller 方法参数。</li>
 *   <li><b>在子容器开启 AOP 并显式导入切面</b>：否则加在 Controller 方法上的
 *       {@code @RequirePermission} / {@code @OperLog} 全部形同虚设（不报错、只是不生效）。</li>
 * </ol>
 *
 * <h3>拦截器路径设计：白名单手写、黑名单排除</h3>
 * <p>用 {@code /api/**} 全拦，再显式放过登录/注册/健康检查。
 * 这样<b>新加的接口默认是被保护的</b>（fail-safe），
 * 而不会出现"新接口忘了加进名单 = 公开接口"的经典安全事故。
 */
@Configuration
@ComponentScan(
        basePackages = "com.lab.cms",
        includeFilters = @ComponentScan.Filter(type = FilterType.ANNOTATION, classes = Controller.class),
        useDefaultFilters = false
)
@EnableWebMvc
@EnableAspectJAutoProxy
@Import({WebLogAspect.class, PermissionAspect.class, RepeatSubmitAspect.class, PageExceptionAdvice.class})
public class SpringMvcConfig implements WebMvcConfigurer {

    @Autowired
    private LoginInterceptor loginInterceptor;

    @Autowired
    private MappingJackson2HttpMessageConverter jacksonMessageConverter;

    @Override
    public void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
        // ⚠️ 必须 add(0, ...)：放末尾永远轮不到它
        converters.add(0, jacksonMessageConverter);
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(0, new CurrentUserArgumentResolver());
    }

    @Override
    public void addFormatters(FormatterRegistry registry) {
        // query string 上的 "2026-11-01 10:00:00" → LocalDateTime
        registry.addConverter(new StringToLocalDateTimeConverter());
    }

    /**
     * V2-JSP 新增：JSP 视图解析。
     *
     * <p>这是 V2-JSP 相对 V2 的<b>唯一视图层改动</b>，不涉及任何业务
     * Controller / Service / Mapper。REST Controller 上的
     * {@code @ResponseBody} 优先级高于视图解析，仍返回 JSON。</p>
     */
    @Override
    public void configureViewResolvers(ViewResolverRegistry registry) {
        registry.jsp("/WEB-INF/jsp/", ".jsp");
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(loginInterceptor)
                .addPathPatterns("/api/**")
                .excludePathPatterns(
                        // 认证三件套：登录必须放行；注册免登录；用户名可用性校验在注册页调用
                        "/api/v1/auth/login",
                        "/api/v1/auth/register",
                        "/api/v1/auth/check-username",
                        // ⚠️ 两个健康检查端点都要放行，它们是两个不同的 Controller：
                        //    · /api/v1/health/**   → HealthController（A 的主干自测端点，
                        //                            /ping 是 9 条验收里"容器启动"的判据）
                        //    · /api/v1/system/health → SystemController（C 的运维端点，带库连通性）
                        //    合并后只留了后者，导致 /api/v1/health/ping 被登录拦截器拦成 401，
                        //    验收第 2 条直接过不了 —— 探活工具本来就不该有登录态。
                        "/api/v1/health/**",
                        "/api/v1/system/health",
                        "/error",
                        "/favicon.ico"
                );
    }

    /**
     * 静态资源映射（F01 计划要加、一直没落地的那一段）。
     *
     * <h3>为什么必须手写</h3>
     * <p>本类上有 {@code @EnableWebMvc} —— 它会把 SpringBoot/Spring 的默认静态资源
     * 处理整段关掉（{@code WebMvcAutoConfigurationAdapter#addResourceHandlers} 不再生效）。
     * 而 {@code ServletContainersInitConfig#getServletMappings()} 又把 DispatcherServlet
     * 映射到 {@code "/"}，于是<b>所有请求都进 Handler 查找</b>：
     * <ul>
     *   <li>{@code /cms-mis/} 与 {@code /cms-mis/index.html} → 没有对应 Controller → 404</li>
     *   <li>{@code /cms-mis/assets/*.js} → 同上 → 404</li>
     * </ul>
     * 症状就是"war 部署成功、接口能调、但浏览器打开是 404"。
     * 之前的 war 里确实带 {@code index.html} 和 {@code assets/}，但没人访问得到。
     *
     * <h3>为什么只列这两个前缀、不使用 {@code addResourceHandler("/**")}</h3>
     * <p>{@code /**} 会把 {@code /api/**} 也一起吃进去，导致
     * "不存在的接口"从统一 JSON 404 变成静态资源 404 页面 ——
     * 那是 {@code throwExceptionIfNoHandlerFound(true)} + GlobalExceptionHandler
     * 特意做出来的统一响应，不能被静态资源兜底破坏。
     */
    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // 前端构建产物：vite build 的 outDir 就是 src/main/webapp，打进 war 后位于 context 根
        registry.addResourceHandler("/assets/**")
                .addResourceLocations("/assets/")
                .setCachePeriod(3600);

        // 单页入口本体。addResourceLocations 写 "/" 而不是 "/index.html"：
        // 前者按"context 根目录 + 请求路径"解析，后者在部分 Servlet 容器里会被当成目录而失效。
        registry.addResourceHandler("/index.html")
                .addResourceLocations("/");

        registry.addResourceHandler("/favicon.ico")
                .addResourceLocations("/");

        // V2-JSP 新增：JSP 页面的样式与脚本。cachePeriod=0 避免改版后浏览器
        // 继续用旧 app.css（这与 A 版踩过的缓存问题同源）。
        registry.addResourceHandler("/static/**")
                .addResourceLocations("/static/")
                .setCachePeriod(0);
    }

    /*
     * V2-JSP：原来的 Vue history fallback 已全部移除。
     * 页面路由由 com.lab.cms.controller.page 下的 JSP 页面 Controller 接管，
     * 不再 forward:/index.html；否则 /login 会与 AuthPageController 的
     * @GetMapping("/login") 产生重复映射。
     */
}
