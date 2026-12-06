package com.lab.cms.aspect;

import com.lab.cms.annotation.RequirePermission;
import com.lab.cms.common.constant.LoginUser;
import com.lab.cms.common.exception.BusinessException;
import com.lab.cms.common.exception.ErrorCode;
import com.lab.cms.config.CurrentUserArgumentResolver;
import com.lab.cms.service.PermissionCacheService;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.aspectj.lang.annotation.Pointcut;
import org.aspectj.lang.reflect.MethodSignature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.stereotype.Component;

import java.lang.reflect.Method;
import java.util.Arrays;

/**
 * 权限校验切面（**垂直越权**防护）。
 *
 * <p>拦截标注了 {@link RequirePermission} 的 Controller 方法，
 * 校验当前登录用户是否拥有所需权限码，未通过抛 {@code BusinessException(FORBIDDEN)}。
 *
 * <h3>与团队主工程版本的唯一差异（本域 C-04 / C-07 的落点）</h3>
 * <p>主工程直接从 {@code LoginUser.permissions}（Session 快照）判断，代价是
 * "管理员改权限后用户必须重新登录才生效"。
 * 本实现改为向 {@link PermissionCacheService} 取权限集合：
 * <ul>
 *   <li>授权 / 回收后由 Service 精确失效缓存 → <b>下一次请求立刻生效</b></li>
 *   <li>Session 里只剩"我是谁"，不再保存权限快照</li>
 * </ul>
 *
 * <h3>⚠️ 本切面不解决水平越权</h3>
 * <p>垂直越权 = "没权限的人调了管理接口" → 本切面解决。
 * 水平越权 = "有权限的人操作了别人的数据" → 必须由 Service 层显式校验
 * （本项目里对应"不能改自己的角色""不能删超管账号"这些规则）。
 *
 * <h3>为什么用 @Before 而不是 @Around</h3>
 * <p>鉴权只需"进方法前判断一次"，不改返回值、不捕获异常。
 * 需要统计耗时/记录结果时才用 {@code @Around}（见 {@link OperLogAspect}）。
 *
 * <h3>为什么切点按注解匹配而不是包路径匹配</h3>
 * <p>包路径切点（{@code execution(* com.lab.cms.controller..*(..))}）在有人挪包、
 * 或用 mock 测试时会静默失效。按注解匹配则保证"只要标了注解就一定被拦"。
 */
@Aspect
@Component
public class PermissionAspect {

    private static final Logger log = LoggerFactory.getLogger(PermissionAspect.class);

    @Autowired
    private PermissionCacheService permissionCacheService;

    /** 切点：标注了 @RequirePermission 的方法 */
    @Pointcut("@annotation(com.lab.cms.annotation.RequirePermission)")
    public void permissionPointcut() {
        // 切点声明，无需实现
    }

    @Before("permissionPointcut()")
    public void checkPermission(JoinPoint joinPoint) {
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        Method method = signature.getMethod();

        // 先找方法上，再找类上（AnnotationUtils 会沿继承链查找，比 getAnnotation 可靠）
        RequirePermission annotation = AnnotationUtils.findAnnotation(method, RequirePermission.class);
        if (annotation == null) {
            return;
        }

        String[] required = annotation.value();
        if (required.length == 0) {
            // 空权限数组是配置错误。fail-safe：拒绝而不是放行
            log.error("权限注解配置错误：{}#{} 未指定权限码",
                    signature.getDeclaringType().getSimpleName(), method.getName());
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "接口权限配置错误，请联系管理员");
        }

        LoginUser user = CurrentUserArgumentResolver.getCurrentUser();
        if (user == null) {
            log.warn("权限校验失败：未登录 | {}#{}",
                    signature.getDeclaringType().getSimpleName(), method.getName());
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }

        boolean superAdmin = Boolean.TRUE.equals(user.getSuperAdmin());
        boolean allowed = annotation.logical() == RequirePermission.Logical.OR
                ? permissionCacheService.hasAnyPermission(user.getUserId(), superAdmin, required)
                : permissionCacheService.hasAllPermissions(user.getUserId(), superAdmin, required);

        if (!allowed) {
            // 用 WARN 而不是 ERROR：大部分越权尝试是"用户点了不该点的按钮"
            log.warn("越权拦截（垂直越权） | user={}(id={}) | 需要权限={} | 逻辑={} | 接口={}#{}",
                    user.getUsername(), user.getUserId(), Arrays.toString(required),
                    annotation.logical(), signature.getDeclaringType().getSimpleName(), method.getName());
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    String.format("没有该操作权限，需要：%s", String.join("、", required)));
        }

        log.debug("权限校验通过 | user={} | 权限={}", user.getUsername(), Arrays.toString(required));
    }
}
