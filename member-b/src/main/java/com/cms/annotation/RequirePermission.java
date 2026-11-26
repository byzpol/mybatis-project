package com.cms.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 权限校验注解（成员C 提供，本模块仅做接入）。
 *
 * <p>标注在 Controller 方法上，由成员C 的 AOP 切面在方法执行前拦截，
 * 校验当前登录用户是否具备指定权限，不通过则抛权限异常。例如审批等
 * 管理员操作：{@code @RequirePermission("category:audit")}。</p>
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RequirePermission {

    /** 权限标识，命名风格 业务域:动作，如 category:audit、category:edit */
    String value();
}
