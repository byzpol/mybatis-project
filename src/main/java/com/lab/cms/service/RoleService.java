package com.lab.cms.service;

import com.lab.cms.common.result.PageResult;
import com.lab.cms.dto.RoleQueryDTO;
import com.lab.cms.dto.RoleSaveDTO;
import com.lab.cms.vo.RoleVO;
import com.lab.cms.vo.UserVO;

import java.util.List;

/**
 * 角色管理服务。
 */
public interface RoleService {

    /** 分页（每条带用户数/权限数） */
    PageResult<RoleVO> page(RoleQueryDTO query);

    /** 全部启用角色（下拉框） */
    List<RoleVO> listAll();

    /** 详情 */
    RoleVO detail(Long id);

    /** 新增 */
    Long create(RoleSaveDTO dto);

    /** 修改 */
    void update(Long id, RoleSaveDTO dto);

    /** 删除（被用户持有 / 内置角色 拒绝） */
    void delete(Long id);

    /** 启用/停用（内置角色拒绝） */
    void changeStatus(Long id, Integer status);

    /** 已授权的权限ID列表 */
    List<Long> getPermissionIds(Long roleId);

    /**
     * 角色授权（全量覆盖）。
     *
     * @return 本次变更摘要，如 "新增 3 个，移除 1 个"
     */
    String grantPermissions(Long roleId, List<Long> permissionIds);

    /** 修改数据范围 */
    void changeDataScope(Long roleId, Integer dataScope);

    /** 该角色下的用户列表 */
    List<UserVO> usersOfRole(Long roleId);
}
