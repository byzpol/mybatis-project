package com.lab.cms.aspect;

import com.lab.cms.annotation.DataScope;
import com.lab.cms.common.constant.LoginUser;
import com.lab.cms.common.enums.DataScopeType;
import com.lab.cms.config.CurrentUserArgumentResolver;
import com.lab.cms.mapper.SysDeptMapper;
import com.lab.cms.service.PermissionCacheService;
import com.lab.cms.support.DataScopeCondition;
import com.lab.cms.support.DataScopeContext;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 数据权限切面：把"这个用户能看到哪些部门的数据"解析成 {@link DataScopeCondition}。
 *
 * <h3>为什么放在切面里算，而不是每个查询方法自己算</h3>
 * <p>数据范围的计算规则只有一份（读角色 → 取最宽档位 → 展开部门子树）。
 * 若每个 Service 各算一遍，早晚会出现"某个列表忘了算"的越权缺口。
 * 放到切面后，业务方法只写一行 {@code @DataScope}，规则不可能漏。
 *
 * <h3>⚠️ 为什么必须在 finally 里 clear</h3>
 * <p>Tomcat 线程是复用的。上下文没清干净，下一个请求会读到上一个用户的部门范围 ——
 * 表现为"偶发看到别的部门的数据"，是极难复现的越权 bug。
 */
@Aspect
@Component
public class DataScopeAspect {

    private static final Logger log = LoggerFactory.getLogger(DataScopeAspect.class);

    @Autowired
    private PermissionCacheService permissionCacheService;

    @Autowired
    private SysDeptMapper sysDeptMapper;

    @Pointcut("@annotation(com.lab.cms.annotation.DataScope)")
    public void dataScopePointcut() {
        // 切点声明，无需实现
    }

    @Around(value = "dataScopePointcut() && @annotation(dataScope)", argNames = "pjp,dataScope")
    public Object around(ProceedingJoinPoint pjp, DataScope dataScope) throws Throwable {
        try {
            LoginUser user = CurrentUserArgumentResolver.getCurrentUser();
            if (user == null) {
                // 未登录：不设置上下文（鉴权层会先把请求拦掉），这里不越权也不放水
                DataScopeContext.clear();
            } else {
                Integer scopeCode = permissionCacheService.getDataScope(user.getUserId());
                DataScopeType mode = DataScopeType.of(scopeCode);
                List<Long> deptIds = resolveDeptIds(mode, user);
                DataScopeCondition condition = new DataScopeCondition(mode, deptIds, user.getUserId(),
                        dataScope.deptColumn(), dataScope.userColumn());
                DataScopeContext.set(condition);
                log.debug("数据权限解析 | user={}(id={}) | {}", user.getUsername(), user.getUserId(),
                        condition.describe());
            }
            return pjp.proceed();
        } finally {
            DataScopeContext.clear();
        }
    }

    /**
     * 按档位展开可见部门：
     * <ul>
     *   <li>全部数据 → 不限制（返回 null）</li>
     *   <li>仅本人 → 不按部门限制（返回 null），由 userColumn 过滤</li>
     *   <li>本部门 → [自己部门]</li>
     *   <li>本部门及以下 / 自定义 → 自己部门 + 全部子孙部门</li>
     * </ul>
     * <p>⚠️ 用户没有部门时返回空列表。消费方（{@code DataScopeHelper} / 各 Service）
     * 见到空列表必须退化成"仅本人"，绝不允许退化成"全部数据"。
     */
    private List<Long> resolveDeptIds(DataScopeType mode, LoginUser user) {
        if (mode == DataScopeType.ALL || mode == DataScopeType.SELF) {
            return null;
        }
        Long deptId = user.getDeptId();
        if (deptId == null) {
            log.warn("用户没有部门，数据权限退化为「仅本人」 | userId={}", user.getUserId());
            return Collections.emptyList();
        }
        if (mode == DataScopeType.DEPT) {
            List<Long> single = new ArrayList<>();
            single.add(deptId);
            return single;
        }
        // 本部门及以下 / 自定义：一趟 FIND_IN_SET 捞出整棵子树
        List<Long> subtree = sysDeptMapper.selectSubtreeIds(deptId);
        return subtree == null ? Collections.emptyList() : subtree;
    }
}
