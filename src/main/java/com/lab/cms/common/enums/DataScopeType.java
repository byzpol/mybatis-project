package com.lab.cms.common.enums;

import lombok.Getter;

/**
 * 部门数据权限范围，对应 {@code sys_role.data_scope}。
 *
 * <p>档位划分与数值顺序参考若依（RuoYi）的 {@code DataScope}：数值越小范围越大，
 * 因此"一个用户有多个角色时取数值最小者"就等于"取范围最宽者"，
 * 不用再写一串 if 比较优先级。
 *
 * <pre>
 *   1 全部数据          → 不加任何部门条件
 *   2 自定义数据        → 按角色配置的部门列表（本实现用 sys_role 上的 data_scope 简化，
 *                        自定义清单落在 sys_dept 的可见集合，见 DataScopeAspect）
 *   3 本部门数据        → dept_id = 当前用户部门
 *   4 本部门及以下数据  → dept_id ∈ (本部门 + 所有子孙部门)
 *   5 仅本人数据        → create_by = 当前用户
 * </pre>
 */
@Getter
public enum DataScopeType {

    ALL(1, "全部数据"),
    CUSTOM(2, "自定义数据"),
    DEPT(3, "本部门数据"),
    DEPT_AND_CHILD(4, "本部门及以下数据"),
    SELF(5, "仅本人数据");

    private final Integer code;
    private final String desc;

    DataScopeType(Integer code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    public static DataScopeType of(Integer code) {
        if (code == null) {
            return SELF;
        }
        for (DataScopeType t : values()) {
            if (t.code.equals(code)) {
                return t;
            }
        }
        // 未知值按最严格处理：宁可少看到数据，不可越权看到
        return SELF;
    }
}
