package com.cms.config;

import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Spring MVC 子容器配置。
 *
 * <p>{@link EnableWebMvc} 开启注解驱动并自动注册 Jackson 消息转换器（JSON）；
 * 扫描 Controller 与全局异常处理器，统一返回体由 {@code @RestControllerAdvice} 生效。</p>
 */
@Configuration
@EnableWebMvc
@ComponentScan(basePackages = {"com.cms.controller", "com.cms.common.exception"})
public class WebConfig implements WebMvcConfigurer {
}
