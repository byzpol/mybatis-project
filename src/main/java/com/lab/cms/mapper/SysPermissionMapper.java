package com.lab.cms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lab.cms.entity.SysPermission;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 权限 Mapper。
 */
@Mapper
public interface SysPermissionMapper extends BaseMapper<SysPermission> {

    /** 查某角色已授权的权限点（授权面板回填用） */
    List<SysPermission> selectByRoleId(@Param("roleId") Long roleId);

    /** 查某角色的权限码集合（逗号分隔，用于变更前后对比） */
    String selectCodesByRoleId(@Param("roleId") Long roleId);

    /** 查某用户可见的菜单（perm_type=1） */
    List<SysPermission> selectMenusByUserId(@Param("userId") Long userId);

    /** 统计子权限数量（删除前校验"有子节点不可删"） */
    Long countByParentId(@Param("parentId") Long parentId);
}
