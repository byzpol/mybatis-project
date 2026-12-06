package com.lab.cms.vo;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.Set;

/**
 * 登录结果视图对象。
 *
 * <h3>为什么返回权限集而不是只返回 token</h3>
 * <p>前端首屏需要：① 侧边栏菜单（按菜单权限过滤）② 按钮级 v-permission 指令的权限表。
 * 登录时一次性返回，省掉一次"再查一次我是谁"的请求。
 * 会话本身走 Cookie（JSESSIONID），所以响应里没有 token 字段。
 */
@Data
public class LoginVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long userId;
    private String username;
    private String nickname;
    private String avatar;
    private Long deptId;
    private String deptName;
    /** 角色码集合，如 ["ROLE_EDITOR"] */
    private Set<String> roles;
    /** 权限码集合，如 ["system:user:list"] */
    private Set<String> permissions;
    /** 是否超级管理员 */
    private Boolean superAdmin;
    /** 生效的数据范围码 */
    private Integer dataScope;
    /** 数据范围文案 */
    private String dataScopeDesc;
    /** 登录时间 */
    private LocalDateTime loginTime;
}
