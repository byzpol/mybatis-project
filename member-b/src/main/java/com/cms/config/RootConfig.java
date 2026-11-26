package com.cms.config;

import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Spring 根容器配置（父容器）。
 *
 * <p>扫描 service、config、common 等后端组件；排除 Controller 与 MVC 配置，
 * 表现层由 {@link WebConfig} 所在的子容器管理，形成父子容器分层。</p>
 */
@Configuration
@ComponentScan(
        basePackages = "com.cms",
        excludeFilters = @ComponentScan.Filter(
                type = FilterType.ASSIGNABLE_TYPE,
                classes = {WebConfig.class, WebMvcConfigurer.class}))
public class RootConfig {
}
