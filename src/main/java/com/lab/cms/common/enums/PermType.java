package com.lab.cms.common.enums;

import lombok.Getter;

/**
 * 权限类型，对应 {@code sys_permission.perm_type}。
 *
 * <p>三级模型是"菜单可见 + 按钮可用 + 接口可调"三件事的同一套实现：
 * 前端用菜单权限渲染侧边栏、用按钮权限控制 v-permission，
 * 后端用接口/按钮权限做 AOP 校验。三者在库里是同构的数据，
 * 于是"给角色授权"这一个动作就能同时改变三处行为。
 */
@Getter
public enum PermType {

    /** 菜单：前端路由与侧边栏 */
    MENU(1, "菜单"),
    /** 按钮：页面内的操作按钮 */
    BUTTON(2, "按钮"),
    /** 接口：纯后端能力，无界面 */
    API(3, "接口");

    private final Integer code;
    private final String desc;

    PermType(Integer code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    public static PermType of(Integer code) {
        if (code == null) {
            return BUTTON;
        }
        for (PermType t : values()) {
            if (t.code.equals(code)) {
                return t;
            }
        }
        return BUTTON;
    }
}
