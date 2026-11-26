package com.cms.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.cms.annotation.RequirePermission;
import com.cms.common.result.Result;
import com.cms.dto.AuditHandleDTO;
import com.cms.entity.CategoryAuditLog;
import com.cms.service.CategoryAuditService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;

/**
 * 分类变更审批接口。
 *
 * <p>统一前缀 /api/category/audit，仅管理员可访问；
 * 提供待审批/历史分页查询与通过、驳回处理。</p>
 */
@RestController
@RequestMapping("/api/category/audit")
public class CategoryAuditController {

    private final CategoryAuditService categoryAuditService;

    public CategoryAuditController(CategoryAuditService categoryAuditService) {
        this.categoryAuditService = categoryAuditService;
    }

    /** 分页查询待审批记录 */
    @GetMapping("/pending")
    @RequirePermission("category:audit")
    public Result<IPage<CategoryAuditLog>> pending(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size) {
        return Result.success(categoryAuditService.pagePending(page, size));
    }

    /** 分页查询全部审批留痕 */
    @GetMapping("/history")
    @RequirePermission("category:audit")
    public Result<IPage<CategoryAuditLog>> history(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size) {
        return Result.success(categoryAuditService.pageHistory(page, size));
    }

    /** 审批通过 */
    @PostMapping("/approve")
    @RequirePermission("category:audit")
    public Result<Void> approve(@Valid @RequestBody AuditHandleDTO dto) {
        categoryAuditService.approve(dto.getLogId(), dto.getOpinion());
        return Result.success();
    }

    /** 审批驳回（意见必填） */
    @PostMapping("/reject")
    @RequirePermission("category:audit")
    public Result<Void> reject(@Valid @RequestBody AuditHandleDTO dto) {
        categoryAuditService.reject(dto.getLogId(), dto.getOpinion());
        return Result.success();
    }
}
