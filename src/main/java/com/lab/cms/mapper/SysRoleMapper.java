package com.lab.cms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.lab.cms.dto.RoleQueryDTO;
import com.lab.cms.entity.SysRole;
import com.lab.cms.vo.RoleVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 角色 Mapper。
 */
@Mapper
public interface SysRoleMapper extends BaseMapper<SysRole> {

    /**
     * 查用户拥有的角色（含 data_scope，登录时用来算生效的数据范围）。
     */
    List<SysRole> selectRolesByUserId(@Param("userId") Long userId);

    /**
     * 角色分页（每条带"用户数 / 权限数"两个统计，一条 SQL 解决，不用 N+1）。
     */
    IPage<RoleVO> selectRolePage(IPage<RoleVO> page, @Param("q") RoleQueryDTO q);

    /**
     * 用户所有角色中最宽的数据范围（数值最小者）。
     * <p>无角色时返回 {@code null}，调用方按「仅本人」兜底。
     */
    Integer selectMinDataScopeByUserId(@Param("userId") Long userId);
}
