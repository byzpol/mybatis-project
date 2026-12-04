package com.cms.controller;

import com.cms.annotation.RequirePermission;
import com.cms.common.result.Result;
import com.cms.dto.CategoryQueryDTO;
import com.cms.dto.CategorySaveDTO;
import com.cms.dto.CategorySortItem;
import com.cms.dto.CategoryStatusDTO;
import com.cms.entity.Category;
import com.cms.service.CategoryService;
import com.cms.vo.CategoryTreeVO;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.util.List;

/**
 * 分类维护接口（多级分类树）。
 *
 * <p>统一前缀 /api/category，返回体统一为 Result。
 * 权限点由成员C 的切面解析 @RequirePermission 后校验。</p>
 */
@RestController
@RequestMapping("/api/category")
@Validated
public class CategoryController {

    private final CategoryService categoryService;

    public CategoryController(CategoryService categoryService) {
        this.categoryService = categoryService;
    }

    /** 查询多级分类树 */
    @GetMapping("/tree")
    @RequirePermission("category:view")
    public Result<List<CategoryTreeVO>> tree() {
        return Result.success(categoryService.tree());
    }

    /** 查询分类详情 */
    @GetMapping("/{id}")
    @RequirePermission("category:view")
    public Result<Category> getById(@PathVariable Long id) {
        return Result.success(categoryService.getById(id));
    }

    /** 新增分类 */
    @PostMapping
    @RequirePermission("category:add")
    public Result<Void> create(@Valid @RequestBody CategorySaveDTO dto) {
        categoryService.create(dto);
        return Result.success();
    }

    /** 编辑分类 */
    @PutMapping
    @RequirePermission("category:edit")
    public Result<Void> update(@Valid @RequestBody CategorySaveDTO dto) {
        categoryService.update(dto);
        return Result.success();
    }

    /** 删除分类（逻辑删除） */
    @DeleteMapping("/{id}")
    @RequirePermission("category:delete")
    public Result<Void> remove(@PathVariable Long id) {
        categoryService.remove(id);
        return Result.success();
    }

    /** 批量排序（拖拽后一次性提交） */
    @PutMapping("/sort")
    @RequirePermission("category:sort")
    public Result<Void> batchSort(@Valid @RequestBody List<CategorySortItem> items) {
        categoryService.batchUpdateSort(items);
        return Result.success();
    }

    /** 提交启用/停用申请（走审批） */
    @PostMapping("/status")
    @RequirePermission("category:audit")
    public Result<Void> submitStatus(@Valid @RequestBody CategoryStatusDTO dto) {
        categoryService.submitStatusChange(dto);
        return Result.success();
    }

    /** 懒加载某父节点的直接子节点 */
    @GetMapping("/children")
    @RequirePermission("category:view")
    public Result<List<Category>> children(@RequestParam(defaultValue = "0") Long parentId) {
        return Result.success(categoryService.listChildren(parentId));
    }

    /** 查询指定根节点下的子树 */
    @GetMapping("/subtree/{rootId}")
    @RequirePermission("category:view")
    public Result<List<CategoryTreeVO>> subtree(@PathVariable Long rootId) {
        return Result.success(categoryService.subtree(rootId));
    }

    /** 多维筛选查询 */
    @PostMapping("/search")
    @RequirePermission("category:view")
    public Result<List<Category>> search(@RequestBody CategoryQueryDTO query) {
        return Result.success(categoryService.search(query));
    }
}
