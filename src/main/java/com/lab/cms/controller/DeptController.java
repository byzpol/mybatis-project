package com.lab.cms.controller;

import com.lab.cms.annotation.OperLog;
import com.lab.cms.annotation.RepeatSubmit;
import com.lab.cms.annotation.RequirePermission;
import com.lab.cms.common.enums.OperType;
import com.lab.cms.common.result.Result;
import com.lab.cms.dto.DeptSaveDTO;
import com.lab.cms.dto.ListQueryDTO;
import com.lab.cms.service.DeptService;
import com.lab.cms.vo.DeptVO;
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
 * 部门管理接口（数据权限的组织架构基础）。
 */
@RestController
@RequestMapping("/api/v1/depts")
public class DeptController {

    @Autowired
    private DeptService deptService;

    /** 平铺列表（带每部门用户数） */
    @GetMapping
    @RequirePermission("system:dept:list")
    public Result<List<DeptVO>> list(ListQueryDTO query) {
        return Result.success(deptService.list(query));
    }

    /** 树形列表 */
    @GetMapping("/tree")
    @RequirePermission("system:dept:list")
    public Result<List<DeptVO>> tree(ListQueryDTO query) {
        return Result.success(deptService.tree(query));
    }

    /** 详情 */
    @GetMapping("/{id}")
    @RequirePermission("system:dept:list")
    public Result<DeptVO> detail(@PathVariable("id") Long id) {
        return Result.success(deptService.detail(id));
    }

    /** 新增 */
    @PostMapping
    @RequirePermission("system:dept:add")
    @OperLog(module = "部门管理", type = OperType.CREATE, desc = "新增部门")
    @RepeatSubmit
    public Result<Long> create(@Valid @RequestBody DeptSaveDTO dto) {
        return Result.success("新增成功", deptService.create(dto));
    }

    /** 修改（支持移动子树，级联维护祖先串） */
    @PutMapping("/{id}")
    @RequirePermission("system:dept:edit")
    @OperLog(module = "部门管理", type = OperType.UPDATE, desc = "修改部门")
    @RepeatSubmit
    public Result<Void> update(@PathVariable("id") Long id,
                               @Valid @RequestBody DeptSaveDTO dto) {
        deptService.update(id, dto);
        return Result.success("修改成功", null);
    }

    /** 删除（有子部门 / 有用户 拒绝） */
    @DeleteMapping("/{id}")
    @RequirePermission("system:dept:delete")
    @OperLog(module = "部门管理", type = OperType.DELETE, desc = "删除部门")
    public Result<Void> delete(@PathVariable("id") Long id) {
        deptService.delete(id);
        return Result.success("删除成功", null);
    }
}
