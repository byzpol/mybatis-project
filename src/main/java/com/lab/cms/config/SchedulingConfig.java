package com.lab.cms.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 定时任务开关（临时授权到期回收等）。
 *
 * <h3>为什么把 {@code @EnableScheduling} 单独放一个配置类</h3>
 * <p>它只应该出现在<b>真实 Web 环境</b>里。单元测试用的根容器是
 * {@code @ContextConfiguration(classes = SpringConfig.class)} —— 如果把这个注解写在
 * {@code SpringConfig} 上，{@code mvn test} 期间后台线程就会真的开始扫描并删除数据库里的授权，
 * 造成"测试改了生产数据"和"断言随机失败"两种后果。
 *
 * <p>因此本类被 {@code SpringConfig} 的组件扫描<b>排除</b>，
 * 只由 {@code ServletContainersInitConfig#getRootConfigClasses()} 显式注册 ——
 * 那条路径只有 Tomcat 启动时才会走到。
 */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
