package com.lab.cms.support;

import com.lab.cms.common.enums.DataScopeType;
import lombok.Getter;

import java.util.Collections;
import java.util.List;

/**
 * 数据权限的解析结果（一条"能看哪些行"的描述）。
 *
 * <p>由 {@code DataScopeAspect} 计算、{@code DataScopeHelper} 消费。
 * 刻意做成不可变对象：切面算出来的东西如果被子查询方法改掉，
 * 排查起来会非常难受（无状态的 ThreadLocal 值最怕被就地修改）。
 */
@Getter
public class DataScopeCondition {

    /** 生效档位 */
    private final DataScopeType mode;

    /** 可见部门ID列表（ALL / SELF 档位为空） */
    private final List<Long> deptIds;

    /** 当前用户ID（SELF 档位用它） */
    private final Long userId;

    /** 部门列名 */
    private final String deptColumn;

    /** 用户列名 */
    private final String userColumn;

    public DataScopeCondition(DataScopeType mode, List<Long> deptIds, Long userId,
                              String deptColumn, String userColumn) {
        this.mode = mode == null ? DataScopeType.SELF : mode;
        this.deptIds = deptIds == null ? Collections.emptyList() : List.copyOf(deptIds);
        this.userId = userId;
        this.deptColumn = deptColumn;
        this.userColumn = userColumn;
    }

    /** 是否需要拼条件（全部数据档位不拼） */
    public boolean hasCondition() {
        return mode != DataScopeType.ALL;
    }

    /**
     * 人话描述，用于：
     * ① 日志（"本次查询按 本部门及以下（100,101,102）过滤"）
     * ② 前端调试面板（演示数据权限时一眼看到当前生效档位）
     */
    public String describe() {
        switch (mode) {
            case ALL:
                return "全部数据";
            case SELF:
                return "仅本人数据（" + userColumn + " = " + userId + "）";
            default:
                return mode.getDesc() + "（" + deptColumn + " IN " + deptIds + "）";
        }
    }
}
