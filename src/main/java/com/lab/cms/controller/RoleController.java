package com.lab.cms.controller;

import com.lab.cms.annotation.OperLog;
import com.lab.cms.annotation.RepeatSubmit;
import com.lab.cms.annotation.RequirePermission;
import com.lab.cms.common.enums.OperType;
import com.lab.cms.common.result.PageResult;
import com.lab.cms.common.result.Result;
import com.lab.cms.dto.DataScopeDTO;
import com.lab.cms.dto.RolePermissionDTO;
import com.lab.cms.dto.RoleQueryDTO;
import com.lab.cms.dto.RoleSaveDTO;
import com.lab.cms.dto.StatusDTO;
import com.lab.cms.service.RoleService;
import com.lab.cms.vo.RoleVO;
import com.lab.cms.vo.UserVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.util.List;

/**
 * 角色管理接口。
 */
@RestController
@RequestMapping("/api/v1/roles")
public class RoleController {

    @Autowired
    private RoleService roleService;

    /** 分页（每条带用户数与权限数） */
    @GetMapping
    @RequirePermission("system:role:list")
    public Result<PageResult<RoleVO>> page(RoleQueryDTO query) {
        return Result.success(roleService.page(query));
    }

    /** 全部启用角色（下拉框，登录即可） */
    @GetMapping("/all")
    public Result<List<RoleVO>> all() {
        return Result.success(roleService.listAll());
    }

    /** 详情 */
    @GetMapping("/{id}")
    @RequirePermission("system:role:list")
    public Result<RoleVO> detail(@PathVariable("id") Long id) {
        return Result.success(roleService.detail(id));
    }

    /** 新增 */
    @PostMapping
    @RequirePermission("system:role:add")
    @OperLog(module = "角色管理", type = OperType.CREATE, desc = "新增角色")
    @RepeatSubmit
    public Result<Long> create(@Valid @RequestBody RoleSaveDTO dto) {
        return Result.success("新增成功", roleService.create(dto));
    }

    /** 修改 */
    @PutMapping("/{id}")
    @RequirePermission("system:role:edit")
    @OperLog(module = "角色管理", type = OperType.UPDATE, desc = "修改角色")
    public Result<Void> update(@PathVariable("id") Long id,
                               @Valid @RequestBody RoleSaveDTO dto) {
        roleService.update(id, dto);
        return Result.success("修改成功", null);
    }

    /** 删除 */
    @DeleteMapping("/{id}")
    @RequirePermission("system:role:delete")
    @OperLog(module = "角色管理", type = OperType.DELETE, desc = "删除角色")
    public Result<Void> delete(@PathVariable("id") Long id) {
        roleService.delete(id);
        return Result.success("删除成功", null);
    }

    /** 启用/停用 */
    @PutMapping("/{id}/status")
    @RequirePermission("system:role:status")
    @OperLog(module = "角色管理", type = OperType.UPDATE, desc = "修改角色状态")
    @RepeatSubmit
    public Result<Void> changeStatus(@PathVariable("id") Long id,
                                     @Valid @RequestBody StatusDTO dto) {
        roleService.changeStatus(id, dto.getStatus());
        return Result.success("状态已更新", null);
    }

    /** 查角色已授权的权限ID列表（授权面板回填） */
    @GetMapping("/{id}/permissions")
    @RequirePermission("system:role:list")
    public Result<List<Long>> permissionIds(@PathVariable("id") Long id) {
        return Result.success(roleService.getPermissionIds(id));
    }

    /**
     * 角色授权（全量覆盖）。
     * <p>返回变更摘要（新增几个、移除几个），前端可直接弹 toast。
     */
    @PutMapping("/{id}/permissions")
    @RequirePermission("system:role:grant")
    @OperLog(module = "角色授权", type = OperType.UPDATE, desc = "角色授权")
    @RepeatSubmit
    public Result<String> grant(@PathVariable("id") Long id,
                                @Valid @RequestBody RolePermissionDTO dto) {
        return Result.success(roleService.grantPermissions(id, dto.getPermissionIds()));
    }

    /** 修改数据范围（1~5 档） */
    @PutMapping("/{id}/data-scope")
    @RequirePermission("system:role:dataScope")
    @OperLog(module = "角色授权", type = OperType.UPDATE, desc = "修改角色数据范围")
    @RepeatSubmit
    public Result<Void> changeDataScope(@PathVariable("id") Long id,
                                        @Valid @RequestBody DataScopeDTO dto) {
        roleService.changeDataScope(id, dto.getDataScope());
        return Result.success("数据范围已更新", null);
    }

    /** 该角色下的用户列表 */
    @GetMapping("/{id}/users")
    @RequirePermission("system:role:list")
    public Result<List<UserVO>> users(@PathVariable("id") Long id) {
        return Result.success(roleService.usersOfRole(id));
    }
}
