package com.lab.cms.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 数据权限注解（行级权限）。
 *
 * <p>加在 Service 的查询方法上，由 {@code DataScopeAspect} 在方法执行前
 * 解析出"当前用户能看到哪些行"，放入 {@code DataScopeContext}；
 * 方法内部通过 {@code DataScopeHelper.apply(wrapper, "dept_id", "create_by")}
 * 把条件拼进 MyBatis-Plus 的 Wrapper。
 *
 * <h3>与 {@code @RequirePermission} 的分工</h3>
 * <table border="1">
 *   <tr><th></th><th>{@code @RequirePermission}</th><th>{@code @DataScope}</th></tr>
 *   <tr><td>层次</td><td>功能级（能不能进这个接口）</td><td>数据级（能看到哪些行）</td></tr>
 *   <tr><td>例子</td><td>能不能调"用户列表"</td><td>列表里能不能看到别的部门的人</td></tr>
 *   <tr><td>落点</td><td>Controller 方法（AOP 前置拦截）</td><td>Service 查询（AOP 注入条件）</td></tr>
 * </table>
 *
 * <h3>为什么条件是"拼进 SQL"而不是"查全量再过滤"</h3>
 * <p>内存过滤在分页场景下是错的：先查 10 条再过滤掉 8 条，前端会看到"每页 2 条"且
 * 总条数错乱。正确做法是把条件交给数据库，让 LIMIT 与 WHERE 一起生效。
 * 这也是若依等框架 {@code @DataScope} 的标准做法。
 *
 * <h3>用法</h3>
 * <pre>
 *   {@code @DataScope(deptColumn = "dept_id", userColumn = "create_by")}
 *   public PageResult&lt;UserVO&gt; page(UserQueryDTO dto) { ... }
 * </pre>
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface DataScope {

    /**
     * 部门列的列名（数据库列名，下划线风格）。
     * <p>为空的 {@code ""} 表示该表没有部门列（如纯关联表），只按"本人"维度过滤。
     */
    String deptColumn() default "dept_id";

    /**
     * 用户列的列名（"谁创建的数据"）。
     * <p>「仅本人」档位用它做 {@code create_by = 当前用户}。
     */
    String userColumn() default "create_by";
}
