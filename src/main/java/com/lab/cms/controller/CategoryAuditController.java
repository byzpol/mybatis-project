package com.lab.cms.controller;

import com.lab.cms.annotation.OperLog;
import com.lab.cms.annotation.RequirePermission;
import com.lab.cms.base.BaseController;
import com.lab.cms.common.enums.OperType;
import com.lab.cms.common.result.PageResult;
import com.lab.cms.common.result.Result;
import com.lab.cms.dto.AuditHandleDTO;
import com.lab.cms.service.CategoryAuditService;
import com.lab.cms.vo.CategoryAuditLogVO;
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
 * <p>来源：B 的 {@code com.cms.controller.CategoryAuditController}。
 *
 * <h2>⚠️ 路径从 {@code /api/category/audit} 改成 {@code /api/v1/category-audits}</h2>
 * <p>B 原来的前缀有两个问题，合并时必须改：
 * <ol>
 *   <li><b>没有 {@code /v1}</b>：本工程 14 个 Controller 全部是
 *       {@code /api/v1/xxx}，前端 axios 的 baseURL 就直接拼到 {@code /api/v1}，
 *       漏一个版本段会让这个模块的所有请求 404；</li>
 *   <li><b>用单数 + 动词（{@code /category/audit}）</b>：其它资源都是复数名词
 *       （{@code /categories}、{@code /articles}）。审批单本身是一种<b>资源</b>
 *       （可以列表、可以按 id 操作），用复数名词 {@code category-audits} 更一致。</li>
 * </ol>
 * <p>⚠️ 这里<b>没有</b>留旧路径的兼容别名。理由：B 的前端页面还没并进来，
 * 不存在"旧页面突然打不开"的风险；留两个路径反而会让
 * {@code PermissionAspect} 的白名单/权限统计出现两份。
 *
 * <h2>为什么审批要单独一个 Controller，不塞进 {@code CategoryController}</h2>
 * <p>{@code CategoryController} 管的是"分类这个资源"（增删改查、树、排序），
 * 审批管的是"审批单这个资源"。分开的好处：
 * <ul>
 *   <li>权限码不同：分类是 {@code category:manage}，审批是 {@code category:audit}。
 *       同一个类里混两套权限，读者要逐个方法看注解才知道边界；</li>
 *   <li>将来"审批"可能扩展到标签、文章以外的对象，单独一个资源路径更好演进。</li>
 * </ul>
 *
 * <h2>⚠️ 两个 GET 都不加 {@code @OperLog}</h2>
 * <p>查询不记操作日志。审批人一天要看十几次待办列表，
 * 每次都写一条 {@code sys_oper_log}，真正的审批动作会被淹掉。
 * 这与 {@code ArticleController} 对查询接口的处理口径一致。
 */
@RestController
@RequestMapping("/api/v1/category-audits")
public class CategoryAuditController extends BaseController {

    private final CategoryAuditService categoryAuditService;

    public CategoryAuditController(CategoryAuditService categoryAuditService) {
        this.categoryAuditService = categoryAuditService;
    }

    /**
     * 分页查询待审批记录（{@code audit_result = 0}，按申请时间正序）。
     *
     * <p>{@code GET /api/v1/category-audits/pending?page=1&size=10}，权限 {@code category:audit}。
     */
    @GetMapping("/pending")
    @RequirePermission("category:audit")
    public Result<PageResult<CategoryAuditLogVO>> pending(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size) {
        return Result.success(categoryAuditService.pagePending(page, size));
    }

    /**
     * 分页查询全部审批留痕（含已通过 / 已驳回，按申请时间倒序）。
     *
     * <p>{@code GET /api/v1/category-audits/history?page=1&size=10}，权限 {@code category:audit}。
     */
    @GetMapping("/history")
    @RequirePermission("category:audit")
    public Result<PageResult<CategoryAuditLogVO>> history(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size) {
        return Result.success(categoryAuditService.pageHistory(page, size));
    }

    /**
     * 审批通过：按快照让变更真正生效。
     *
     * <p>{@code POST /api/v1/category-audits/approve}，请求体 {@code {"logId":1,"opinion":"同意"}}。
     *
     * <p>⚠️ 入参是 <b>{@code logId}（审批单 ID）</b>，不是 {@code categoryId} ——
     * 见 {@link AuditHandleDTO} 的类注释。
     */
    @PostMapping("/approve")
    @RequirePermission("category:audit")
    @OperLog(module = "分类管理", type = OperType.AUDIT, desc = "分类审批通过")
    public Result<Void> approve(@Valid @RequestBody AuditHandleDTO dto) {
        categoryAuditService.approve(dto.getLogId(), dto.getOpinion(), requireCurrentUserId());
        return Result.<Void>success("审批通过", null);
    }

    /**
     * 审批驳回：变更不生效，分类按快照恢复；<b>意见必填</b>。
     *
     * <p>{@code POST /api/v1/category-audits/reject}，请求体 {@code {"logId":1,"opinion":"名称不规范"}}。
     *
     * <p>⚠️ 驳回意见必填的校验在 Service 层（{@code reject} 第一行），
     * 不在 DTO 上加 {@code @NotBlank} —— 因为通过时这个字段是允许为空的，
     * 同一个 DTO 服务两个方向，注解没法表达"只在驳回时必填"。
     */
    @PostMapping("/reject")
    @RequirePermission("category:audit")
    @OperLog(module = "分类管理", type = OperType.AUDIT, desc = "分类审批驳回")
    public Result<Void> reject(@Valid @RequestBody AuditHandleDTO dto) {
        categoryAuditService.reject(dto.getLogId(), dto.getOpinion(), requireCurrentUserId());
        return Result.<Void>success("已驳回", null);
    }
}
