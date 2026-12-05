package com.lab.cms.config;

import com.lab.cms.aspect.WebLogAspect;
import com.lab.cms.aspect.PermissionAspect;
import com.lab.cms.aspect.RepeatSubmitAspect;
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
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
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
@Import({WebLogAspect.class, PermissionAspect.class, RepeatSubmitAspect.class})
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

        // 成员B 的原生控制台（并入时由 maven-war-plugin 的 webResources 打进 <ctx>/console-b/）。
        // ⚠️ 同一份 webapp 里还有一条 /assets/**，这里必须单独再列一条：
        //    console-b 下的文件是 static/**，不是 assets/**，不注册就同样 404。
        registry.addResourceHandler("/console-b/**")
                .addResourceLocations("/console-b/")
                .setCachePeriod(3600);
    }

    /**
     * 前端 history 路由的 fallback。
     *
     * <h3>为什么需要</h3>
     * <p>路由用的是 {@code createWebHistory}（不是 hash 模式），URL 是干净的
     * {@code /cms-mis/articles/list}。但用户按 F5 刷新时，浏览器真的会去请求
     * {@code /cms-mis/articles/list} —— 这个路径在后端没有 Controller，
     * 不配 fallback 就是 404。
     *
     * <h3>为什么逐个列、不用 {@code /**} 一把兜</h3>
     * <p>同 {@code addResourceHandlers}：{@code /**} 会把不存在的 {@code /api/**}
     * 也转发到 index.html，前端拿到一段 HTML 却以为是 JSON，报错信息会变得莫名其妙。
     * 这里只列 {@code router/index.js} 里真实存在的页面路由，新增页面时同步加一行。
     *
     * <h3>与 {@code throwExceptionIfNoHandlerFound(true)} 的关系</h3>
     * <p>注册在 ViewController 上的路径会先被匹配到，不会再抛
     * {@code NoHandlerFoundException}；没注册的未知路径仍然走
     * GlobalExceptionHandler 的统一 JSON 404 —— 两种行为并存，互不干扰。
     */
    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        // 根路径：浏览器输 http://host:8080/cms-mis/ 时落到这里
        registry.addViewController("/").setViewName("forward:/index.html");

        // 免登录页
        registry.addViewController("/login").setViewName("forward:/index.html");

        // 文章域（成员A）
        registry.addViewController("/articles/**").setViewName("forward:/index.html");

        // 内容域（成员B）
        registry.addViewController("/categories").setViewName("forward:/index.html");
        registry.addViewController("/tags").setViewName("forward:/index.html");

        // 用户与权限（成员C）
        registry.addViewController("/users").setViewName("forward:/index.html");
        registry.addViewController("/roles").setViewName("forward:/index.html");
        // 成员C 合并进来后新增的三个页面：缺了这几行，F5 刷新是 404（前端能点进去，刷新就废）
        registry.addViewController("/permissions").setViewName("forward:/index.html");
        registry.addViewController("/depts").setViewName("forward:/index.html");
        registry.addViewController("/approvals").setViewName("forward:/index.html");
        registry.addViewController("/export-tasks").setViewName("forward:/index.html");

        // 日志与统计（成员D）
        registry.addViewController("/logs/**").setViewName("forward:/index.html");
        registry.addViewController("/reports").setViewName("forward:/index.html");
        registry.addViewController("/audit/**").setViewName("forward:/index.html");
        registry.addViewController("/search").setViewName("forward:/index.html");

        // 个人信息（A，F08）与错误页
        registry.addViewController("/profile").setViewName("forward:/index.html");
        registry.addViewController("/403").setViewName("forward:/index.html");
    }
}
