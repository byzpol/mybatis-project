package com.lab.cms.vo;

import lombok.Data;

import java.io.Serializable;
import java.util.List;
import java.util.Set;

/**
 * {@code GET /api/v1/auth/current} 的返回体：当前登录用户 + 权限 + 菜单树。
 *
 * <h3>为什么要单独一个 VO</h3>
 * <p>前端刷新页面后（Session 还在）需要重建"我是谁、我能看到哪些菜单"的完整状态。
 * 与 {@link LoginVO} 的区别：这里多一棵 {@code menus} 树（前端直接渲染侧边栏），
 * 少一个 {@code loginTime}（刷新时没有意义）。
 */
@Data
public class CurrentUserVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long userId;
    private String username;
    private String nickname;
    private String avatar;
    private Long deptId;
    private String deptName;
    private Set<String> roles;
    private Set<String> permissions;
    private Boolean superAdmin;
    private Integer dataScope;
    private String dataScopeDesc;
    /** 当前用户可见的菜单树（perm_type=1 且有权限的那些） */
    private List<PermissionVO> menus;
}
