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
}
