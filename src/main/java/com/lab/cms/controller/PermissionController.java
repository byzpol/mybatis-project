package com.lab.cms.controller;

import com.lab.cms.annotation.OperLog;
import com.lab.cms.annotation.RepeatSubmit;
import com.lab.cms.annotation.RequirePermission;
import com.lab.cms.common.enums.OperType;
import com.lab.cms.common.result.Result;
import com.lab.cms.dto.ListQueryDTO;
import com.lab.cms.dto.PermissionSaveDTO;
import com.lab.cms.service.PermissionService;
import com.lab.cms.vo.PermissionMatrixVO;
import com.lab.cms.vo.PermissionVO;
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
 * 权限点管理接口（菜单 / 按钮 / 接口三级）。
 */
@RestController
@RequestMapping("/api/v1/permissions")
public class PermissionController {

    @Autowired
    private PermissionService permissionService;

    /** 平铺列表（可按关键字/类型/状态过滤） */
    @GetMapping
    @RequirePermission("system:perm:list")
    public Result<List<PermissionVO>> list(ListQueryDTO query) {
        return Result.success(permissionService.list(query));
    }

    /** 树形列表 */
    @GetMapping("/tree")
    @RequirePermission("system:perm:list")
    public Result<List<PermissionVO>> tree(ListQueryDTO query) {
        return Result.success(permissionService.tree(query));
    }

    /** 全量权限树（角色授权面板左侧） */
    @GetMapping("/menu-tree")
    @RequirePermission("system:role:grant")
    public Result<List<PermissionVO>> menuTree() {
        return Result.success(permissionService.menuTree());
    }

    /** 角色 × 权限矩阵（答辩演示"权限矩阵图"用） */
    @GetMapping("/matrix")
    @RequirePermission("system:perm:list")
    public Result<PermissionMatrixVO> matrix() {
        return Result.success(permissionService.matrix());
    }

    /** 详情 */
    @GetMapping("/{id}")
    @RequirePermission("system:perm:list")
    public Result<PermissionVO> detail(@PathVariable("id") Long id) {
        return Result.success(permissionService.detail(id));
    }

    /** 新增 */
    @PostMapping
    @RequirePermission("system:perm:add")
    @OperLog(module = "权限管理", type = OperType.CREATE, desc = "新增权限点")
    @RepeatSubmit
    public Result<Long> create(@Valid @RequestBody PermissionSaveDTO dto) {
        return Result.success("新增成功", permissionService.create(dto));
    }

    /** 修改 */
    @PutMapping("/{id}")
    @RequirePermission("system:perm:edit")
    @OperLog(module = "权限管理", type = OperType.UPDATE, desc = "修改权限点")
    @RepeatSubmit
    public Result<Void> update(@PathVariable("id") Long id,
                               @Valid @RequestBody PermissionSaveDTO dto) {
        permissionService.update(id, dto);
        return Result.success("修改成功", null);
    }

    /** 删除（有子节点 / 被角色使用 拒绝） */
    @DeleteMapping("/{id}")
    @RequirePermission("system:perm:delete")
    @OperLog(module = "权限管理", type = OperType.DELETE, desc = "删除权限点")
    public Result<Void> delete(@PathVariable("id") Long id) {
        permissionService.delete(id);
        return Result.success("删除成功", null);
    }
}
