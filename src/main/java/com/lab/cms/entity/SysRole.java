package com.lab.cms.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 角色实体，对应表 {@code sys_role}。
 *
 * <h3>data_scope：数据权限的唯一来源</h3>
 * <p>角色的数据范围决定"这个角色能看到哪些行"。用户的有效范围取
 * <b>其全部角色中范围最宽的那一个</b>（数值最小者），见
 * {@code DataScopeAspect#resolveScope}。把范围放在角色上而不是用户上，
 * 是若依等框架的成熟做法：同一个人换角色，数据范围自动跟着变。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_role")
public class SysRole extends com.lab.cms.base.BaseEntity {

    private static final long serialVersionUID = 1L;

    /** 角色编码，唯一，如 ROLE_EDITOR */
    @TableField("role_code")
    private String roleCode;

    /** 角色名称，如 编辑 */
    @TableField("role_name")
    private String roleName;

    /** 角色描述 */
    @TableField("description")
    private String description;

    /** 数据范围：1=全部 2=自定义 3=本部门 4=本部门及以下 5=仅本人 */
    @TableField("data_scope")
    private Integer dataScope;

    /** 排序号 */
    @TableField("sort")
    private Integer sort;

    /** 状态：0=停用 1=启用 */
    @TableField("status")
    private Integer status;

    /**
     * 该角色下的用户数（非表字段，列表页展示用）。
     * <p>{@code @TableField(exist = false)} 告诉 MP 不要把它当列，
     * 否则自动生成的 SQL 会因为"找不到列 user_count"而报错。
     */
    @TableField(exist = false)
    private Long userCount;

    /** 该角色已授权的权限数（非表字段） */
    @TableField(exist = false)
    private Long permissionCount;
}
