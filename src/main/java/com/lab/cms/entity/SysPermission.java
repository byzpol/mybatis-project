package com.lab.cms.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 权限实体，对应表 {@code sys_permission}。
 *
 * <h3>三级权限模型（perm_type）</h3>
 * <ul>
 *   <li>{@code 1 = 菜单}：决定前端菜单/路由是否渲染，如 {@code system:user:menu}</li>
 *   <li>{@code 2 = 按钮}：决定页面里的按钮是否可见可用，如 {@code system:user:add}</li>
 *   <li>{@code 3 = 接口}：纯后端能力，无界面，如 {@code system:cache:manage}</li>
 * </ul>
 * <p>三者共用一张表、一套编码规则（{@code 资源:动作}），
 * 好处是"授权"这一个动作就能同时覆盖菜单、按钮、接口 —— 权限矩阵天然对齐。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_permission")
public class SysPermission extends com.lab.cms.base.BaseEntity {

    private static final long serialVersionUID = 1L;

    /** 权限编码，唯一，如 system:user:add */
    @TableField("permission_code")
    private String permissionCode;

    /** 权限名称 */
    @TableField("permission_name")
    private String permissionName;

    /** 类型：1=菜单 2=按钮 3=接口 */
    @TableField("perm_type")
    private Integer permType;

    /** 父级ID，0=顶级 */
    @TableField("parent_id")
    private Long parentId;

    /** 前端路由（菜单类）或接口路径（按钮/接口类） */
    @TableField("path")
    private String path;

    /** HTTP 方法（接口类权限才有值） */
    @TableField("http_method")
    private String httpMethod;

    /** 菜单图标 */
    @TableField("icon")
    private String icon;

    /** 排序号 */
    @TableField("sort")
    private Integer sort;

    /** 状态：0=停用 1=启用 */
    @TableField("status")
    private Integer status;
}
