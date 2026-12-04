package com.cms.config;

import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Spring MVC 子容器配置。
 *
 * <p>{@link EnableWebMvc} 开启注解驱动并自动注册 Jackson 消息转换器（JSON）；
 * 扫描 Controller 与全局异常处理器，统一返回体由 {@code @RestControllerAdvice} 生效。</p>
 *
 * <p>DispatcherServlet 映射 "/"，会接管全部请求，因此这里显式配置静态资源映射，
 * 让前端页面与 css/js 可被访问；并把根路径 "/" 重定向到 index.html。</p>
 */
@Configuration
@EnableWebMvc
@ComponentScan(basePackages = {"com.cms.controller", "com.cms.common.exception"})
public class WebConfig implements WebMvcConfigurer {

    /** 静态资源：前端页面与 /static 下的 css、js */
    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/static/**")
                .addResourceLocations("/static/");
        registry.addResourceHandler("/index.html")
                .addResourceLocations("/index.html");
        registry.addResourceHandler("/favicon.ico")
                .addResourceLocations("/favicon.ico");
    }

    /** 访问应用根路径时打开前端首页 */
    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addViewController("/").setViewName("redirect:/index.html");
    }
}
