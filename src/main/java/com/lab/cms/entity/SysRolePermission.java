package com.lab.cms.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 角色-权限关联实体，对应表 {@code sys_role_permission}。
 *
 * <p>授权（grant）与回收（revoke）都落在这张表上：
 * 授权 = 批量插入；回收 = 批量逻辑删除。
 * 权限变更审批通过后，也是在这一层做"全量覆盖"（先删后插），
 * 保证"角色最终拥有哪些权限"与工单上的清单严格一致。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_role_permission")
public class SysRolePermission extends com.lab.cms.base.BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableField("role_id")
    private Long roleId;

    @TableField("permission_id")
    private Long permissionId;
}
