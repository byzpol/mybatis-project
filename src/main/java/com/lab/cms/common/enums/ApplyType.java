package com.lab.cms.common.enums;

import lombok.Getter;

/**
 * 工单类型枚举，对应 {@code sys_apply_approval.apply_type}。
 *
 * <h3>为什么用枚举而不是 int 常量散落各处</h3>
 * <p>类型值要出现在 Service 分支、SQL 条件、前端字典三处。用枚举：
 * 拼错编译不过；{@code switch} 漏分支 IDEA 会提示；文案与值绑定在一处。
 */
@Getter
public enum ApplyType {

    /** 角色申请：普通用户申请获得某个角色 */
    ROLE_APPLY(1, "角色申请"),

    /** 权限变更：给某个角色增加/调整权限点 */
    PERM_CHANGE(2, "权限变更"),

    /** 权限回收：把某个角色的部分权限收回，或收回用户的角色 */
    PERM_RECOVER(3, "权限回收"),

    /**
     * 临时授权：给用户授予某个角色，但带生效期与到期时间。
     * <p>到期后由定时任务自动回收（{@code GrantExpireService}），
     * 这样"试用期权限""项目期权限"不会因为忘记回收而长期留权。
     */
    TEMP_GRANT(4, "临时授权");

    private final Integer code;
    private final String desc;

    ApplyType(Integer code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    /** 按 code 反查，找不到返回 null（用于入参校验） */
    public static ApplyType of(Integer code) {
        if (code == null) {
            return null;
        }
        for (ApplyType t : values()) {
            if (t.code.equals(code)) {
                return t;
            }
        }
        return null;
    }
}
