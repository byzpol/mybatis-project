package com.lab.cms.config;

import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.PropertySource;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * Spring 根容器配置（业务层 / 持久层 / 切面 / 数据源 / 事务）。
 *
 * <h3>双容器结构（与团队主工程一致）</h3>
 * <pre>
 *   根容器（本类）        ：Service / Mapper / 事务 / 数据源 / @Aspect
 *   子容器（SpringMvcConfig）：@Controller / 消息转换器 / 拦截器
 * </pre>
 * <p>子容器能看到父容器的 Bean，父容器看不到子容器 ——
 * 「Web 层可依赖业务层、业务层不可反向依赖 Web 层」这条分层纪律由容器结构强制保证。
 *
 * <h3>⚠️ 为什么排除 @Controller 与 @EnableWebMvc</h3>
 * <p>若根容器也扫 {@code @Controller}，同一个 Controller 会在父子容器各建一份实例：
 * 实际生效的是子容器那份，父容器那份成为"死对象"，但它仍参与 AOP 代理创建 ——
 * 症状是"切面看起来没生效"或"注入的依赖为 null"，极难定位。
 *
 * <h3>⚠️ 为什么 @EnableAspectJAutoProxy 两处都要写</h3>
 * <p>自动代理创建器是<b>容器级</b>的：根容器开的 AOP 管不到子容器里的 Controller。
 * 因此这里开一次（服务于 Service 上的 {@code @DataScope}），
 * {@link SpringMvcConfig} 再开一次（服务于 Controller 上的 {@code @RequirePermission}、
 * {@code @OperLog}）。少写任何一处都会导致对应注解"静默失效"。
 *
 * <h3>⚠️ 为什么切面【不】交给组件扫描，而是各自 @Import</h3>
 * <p>踩过的坑：{@code AbstractAdvisorAutoProxyCreator} 找 Advisor 时用的是
 * {@code BeanFactoryUtils.beanNamesForTypeIncludingAncestors}，<b>会把父容器的 Advisor 也算进来</b>。
 * 于是同一个 {@code @Aspect} 如果在根容器被扫描到、又在子容器被 {@code @Import}，
 * 就变成两个不同的 Bean，子容器里的 Controller 会被<b>通知两次</b>——
 * 症状是 {@code @OperLog} 一次请求写两条 {@code sys_oper_log}
 * （2026-11-25 真机冒烟实测抓到，两条差一条 cost_time=0）。
 * <p>所以现在的口径是：扫描一律排除 {@code @Aspect}，每个容器只 {@code @Import} 它真正需要的切面——
 * 根容器要 {@code @DataScope}（作用在 Service 方法上），
 * 子容器要 {@code @RequirePermission} / {@code @OperLog} / {@code @RepeatSubmit}（作用在 Controller 方法上）。
 */
@Configuration
@ComponentScan(
        basePackages = "com.lab.cms",
        excludeFilters = {
                @ComponentScan.Filter(type = FilterType.ANNOTATION, classes = Controller.class),
                @ComponentScan.Filter(type = FilterType.ANNOTATION, classes = EnableWebMvc.class),
                // ⚠️ 调度开关只在真实 Web 环境由 ServletContainersInitConfig 显式注册；
                //    若被组件扫描带进来，mvn test 期间后台线程会真的去删数据库里的到期授权。
                @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = SchedulingConfig.class),
                // ⚠️ 切面一律不靠扫描进根容器（理由见类注释最后一段：会双份生效，日志写两条）
                @ComponentScan.Filter(type = FilterType.ANNOTATION,
                        classes = org.aspectj.lang.annotation.Aspect.class)
        }
)
@PropertySource("classpath:db.properties")
@EnableTransactionManagement
@EnableAspectJAutoProxy
@org.springframework.context.annotation.Import(com.lab.cms.aspect.DataScopeAspect.class)
public class SpringConfig {
}
