package com.lab.cms.vo;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 权限矩阵视图对象：角色 × 权限的矩阵快照。
 *
 * <p>答辩演示"RBAC 权限矩阵"时一张图讲完：
 * 左边是全部权限点（树），右边是每个角色勾没勾。
 * 数据由一次查询（角色列表 + 权限列表 + 授权关系）在内存里组装，
 * 不返回 N×M 的笛卡尔查询结果。
 */
@Data
public class PermissionMatrixVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 全部角色（列） */
    private List<RoleVO> roles;

    /** 全部权限点（行，树形） */
    private List<PermissionVO> permissions;

    /** 授权关系：键为角色ID，值为该角色拥有的权限ID列表 */
    private java.util.Map<Long, List<Long>> rolePermissions;
}
