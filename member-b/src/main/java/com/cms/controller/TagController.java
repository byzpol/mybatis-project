package com.cms.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.cms.annotation.RequirePermission;
import com.cms.common.result.Result;
import com.cms.dto.TagSaveDTO;
import com.cms.dto.TagStatusDTO;
import com.cms.entity.Tag;
import com.cms.service.TagService;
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

/**
 * 标签库维护接口。
 *
 * <p>统一前缀 /api/tag，提供标签分页、详情、新增、编辑、启停与删除。</p>
 */
@RestController
@RequestMapping("/api/tag")
public class TagController {

    private final TagService tagService;

    public TagController(TagService tagService) {
        this.tagService = tagService;
    }

    /** 分页查询标签，支持名称模糊、状态筛选 */
    @GetMapping
    @RequirePermission("tag:view")
    public Result<IPage<Tag>> page(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String tagName,
            @RequestParam(required = false) Integer status) {
        return Result.success(tagService.page(page, size, tagName, status));
    }

    /** 查询标签详情 */
    @GetMapping("/{id}")
    @RequirePermission("tag:view")
    public Result<Tag> getById(@PathVariable Long id) {
        return Result.success(tagService.getById(id));
    }

    /** 新增标签 */
    @PostMapping
    @RequirePermission("tag:add")
    public Result<Void> create(@Valid @RequestBody TagSaveDTO dto) {
        tagService.create(dto);
        return Result.success();
    }

    /** 编辑标签 */
    @PutMapping
    @RequirePermission("tag:edit")
    public Result<Void> update(@Valid @RequestBody TagSaveDTO dto) {
        tagService.update(dto);
        return Result.success();
    }

    /** 启用/停用标签 */
    @PutMapping("/status")
    @RequirePermission("tag:edit")
    public Result<Void> changeStatus(@Valid @RequestBody TagStatusDTO dto) {
        tagService.changeStatus(dto);
        return Result.success();
    }

    /** 删除标签（被引用时拒绝） */
    @DeleteMapping("/{id}")
    @RequirePermission("tag:delete")
    public Result<Void> remove(@PathVariable Long id) {
        tagService.remove(id);
        return Result.success();
    }
}
