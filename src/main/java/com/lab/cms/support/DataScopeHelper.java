package com.lab.cms.support;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.lab.cms.common.enums.DataScopeType;

import java.util.List;

/**
 * 数据权限落地工具：把 {@link DataScopeCondition} 拼进 MyBatis-Plus 的 Wrapper。
 *
 * <h3>为什么用 Wrapper 而不是手写 SQL</h3>
 * <p>用 {@code wrapper.in(col, ids)} / {@code wrapper.eq(col, val)} 这类 API，
 * 生成的 SQL 一定是 {@code ?} 占位符绑定参数，天然没有注入面。
 * 反过来，"拼字符串再 apply(sql)"看似省事，实际是把注入风险和控制流都交给了字符串。
 *
 * <h3>为什么参数是列名而不是写死 dept_id</h3>
 * <p>不同表的部门列名可能不同（sys_user 是 dept_id，将来内容表可能是 owner_dept_id），
 * 由注解声明、由调用方传入，工具类只负责按同一套规则拼条件。
 */
public final class DataScopeHelper {

    private DataScopeHelper() {
    }

    /**
     * 按当前上下文给 Wrapper 追加数据权限条件。
     *
     * <p>用法（Service 里）：
     * <pre>
     *   QueryWrapper&lt;SysUser&gt; wrapper = new QueryWrapper&lt;&gt;();
     *   DataScopeHelper.apply(wrapper, "dept_id", "create_by");
     * </pre>
     *
     * @param wrapper    查询条件
     * @param deptColumn 部门列名（为空表示该表没有部门维度）
     * @param userColumn 用户列名（"谁创建的数据"）
     * @return 传入的 wrapper（便于链式调用）
     */
    public static <T> QueryWrapper<T> apply(QueryWrapper<T> wrapper, String deptColumn, String userColumn) {
        DataScopeCondition cond = DataScopeContext.get();
        if (cond == null || !cond.hasCondition()) {
            return wrapper;
        }

        DataScopeType mode = cond.getMode();
        if (mode == DataScopeType.SELF) {
            // 「仅本人」：只按用户列过滤，忽略部门维度
            if (userColumn != null && !userColumn.isEmpty() && cond.getUserId() != null) {
                wrapper.eq(userColumn, cond.getUserId());
            }
            return wrapper;
        }

        // 部门类档位（本部门 / 本部门及以下 / 自定义）
        List<Long> deptIds = cond.getDeptIds();
        if (deptColumn == null || deptColumn.isEmpty()) {
            return wrapper;
        }
        if (deptIds == null || deptIds.isEmpty()) {
            // ⚠️ 安全兜底：本该按部门过滤，却解析不出任何部门时，
            // 绝不能退化成"不过滤"（那等于越权看全量）。
            // 这里退化成"仅本人"，宁可少看，不可多看。
            if (userColumn != null && !userColumn.isEmpty() && cond.getUserId() != null) {
                wrapper.eq(userColumn, cond.getUserId());
            }
            return wrapper;
        }
        wrapper.in(deptColumn, deptIds);
        return wrapper;
    }

    /** 当前生效的数据范围描述（无上下文时返回"未限定"） */
    public static String describe() {
        DataScopeCondition cond = DataScopeContext.get();
        return cond == null ? "未限定" : cond.describe();
    }
}
