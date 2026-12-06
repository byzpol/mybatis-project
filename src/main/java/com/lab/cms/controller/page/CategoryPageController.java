package com.lab.cms.controller.page;

import com.lab.cms.common.constant.LoginUser;
import com.lab.cms.common.constant.SessionConstant;
import com.lab.cms.common.enums.CategoryStatusEnum;
import com.lab.cms.common.exception.BusinessException;
import com.lab.cms.common.exception.ErrorCode;
import com.lab.cms.common.result.PageResult;
import com.lab.cms.dto.CategoryQueryDTO;
import com.lab.cms.dto.CategorySaveDTO;
import com.lab.cms.service.CategoryAuditService;
import com.lab.cms.service.CategoryService;
import com.lab.cms.vo.CategoryAuditLogVO;
import com.lab.cms.vo.CategoryVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import javax.servlet.http.HttpSession;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 分类域页面控制器（V2-JSP）。
 *
 * <p>与 A 单域版本的最大差异：V2 的分类是 <b>5 态</b>
 * （0 草稿 / 1 待审批 / 2 已启用 / 3 已驳回 / 4 已停用），
 * 审批动作按 <b>审批流水 ID</b> 提交，而不是按分类 ID。</p>
 *
 * <p>页面只负责：接参数 → 调 V2 的 {@link CategoryService} /
 * {@link CategoryAuditService} → 放 Model。所有状态机与快照逻辑都在 Service 里。</p>
 */
@Controller
@RequestMapping("/category")
public class CategoryPageController {

    @Autowired
    private CategoryService categoryService;

    @Autowired
    private CategoryAuditService categoryAuditService;

    // ==================================================================
    //  一、列表
    // ==================================================================

    @GetMapping("/list")
    public String list(CategoryQueryDTO query,
                       @RequestParam(value = "auditStatus", required = false) Integer auditStatus,
                       Model model, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "category:view");

        // 兼容旧链接 /category/list?auditStatus=0|1|2：
        // 0 待审批 -> status=1，1 已生效 -> status=2，2 已驳回 -> status=3。
        if (auditStatus != null && query.getStatus() == null) {
            switch (auditStatus) {
                case 0:
                    query.setStatus(CategoryStatusEnum.PENDING.getCode());
                    break;
                case 1:
                    query.setStatus(CategoryStatusEnum.ENABLED.getCode());
                    break;
                case 2:
                    query.setStatus(CategoryStatusEnum.REJECTED.getCode());
                    break;
                default:
                    break;
            }
        }

        model.addAttribute("pageData", categoryService.pageCategories(query));
        model.addAttribute("query", query);
        model.addAttribute("roots", categoryService.listTree());

        // 待审批数量独立查一次；当前页 records 里未必包含待审批行。
        CategoryQueryDTO pendingQuery = new CategoryQueryDTO();
        pendingQuery.setStatus(CategoryStatusEnum.PENDING.getCode());
        pendingQuery.setPage(1);
        pendingQuery.setSize(1);
        model.addAttribute("pendingCount", categoryService.pageCategories(pendingQuery).getTotal());

        model.addAttribute("activeMenu", "category-list");
        model.addAttribute("pageTitle", "分类管理");
        model.addAttribute("canManage", user.hasPermission("category:manage"));
        model.addAttribute("canAudit", user.hasPermission("category:audit"));
        return "category/list";
    }

    // ==================================================================
    //  二、表单页（新建 / 编辑共用 edit.jsp）
    // ==================================================================

    @GetMapping("/create")
    public String createForm(Model model, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "category:manage");

        CategorySaveDTO form = new CategorySaveDTO();
        form.setSortNo(10);
        model.addAttribute("form", form);
        model.addAttribute("roots", categoryService.listTree());
        model.addAttribute("editing", Boolean.FALSE);

        model.addAttribute("activeMenu", "category-list");
        model.addAttribute("pageTitle", "新建分类");
        return "category/edit";
    }

    @GetMapping("/edit/{id}")
    public String editForm(@PathVariable("id") Long id, Model model, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "category:manage");

        CategoryVO category = categoryService.getCategory(id);

        CategorySaveDTO form = new CategorySaveDTO();
        form.setCategoryCode(category.getCategoryCode());
        form.setCategoryName(category.getCategoryName());
        form.setParentId(category.getParentId());
        form.setSortNo(category.getSortNo());
        form.setDescription(category.getDescription());

        model.addAttribute("form", form);
        model.addAttribute("category", category);
        model.addAttribute("roots", categoryService.listTree());
        model.addAttribute("editing", Boolean.TRUE);

        if (category.getParentId() != null && category.getParentId() != 0L) {
            model.addAttribute("parentName",
                    categoryService.getCategory(category.getParentId()).getCategoryName());
        }

        model.addAttribute("activeMenu", "category-list");
        model.addAttribute("pageTitle", "编辑分类");
        return "category/edit";
    }

    // ==================================================================
    //  三、详情页（含审批流水与审批表单）
    // ==================================================================

    @GetMapping("/detail/{id}")
    public String detail(@PathVariable("id") Long id, Model model, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "category:view");

        CategoryVO category = categoryService.getCategory(id);

        // V2 没有"按分类查流水"的接口，pageHistory 一页给 100 条后按 categoryId 过滤。
        // 分类审批单量很小（演示库 1 条），这个上限足够；若将来量大，应补专用查询。
        PageResult<CategoryAuditLogVO> history = categoryAuditService.pageHistory(1, 100);
        List<CategoryAuditLogVO> logs = history.getRecords().stream()
                .filter(log -> id.equals(log.getCategoryId()))
                .collect(Collectors.toList());

        Long pendingLogId = logs.stream()
                .filter(log -> Integer.valueOf(0).equals(log.getAuditResult()))
                .map(CategoryAuditLogVO::getId)
                .findFirst()
                .orElse(null);

        model.addAttribute("category", category);
        model.addAttribute("auditLogs", logs);
        model.addAttribute("pendingLogId", pendingLogId);
        model.addAttribute("canAuditNow",
                user.hasPermission("category:audit") && pendingLogId != null);

        model.addAttribute("activeMenu", "category-list");
        model.addAttribute("pageTitle", "分类详情");
        model.addAttribute("canManage", user.hasPermission("category:manage"));
        model.addAttribute("canAudit", user.hasPermission("category:audit"));
        return "category/detail";
    }

    // ==================================================================
    //  四、写操作（全部 PRG）
    // ==================================================================

    @PostMapping("/create")
    public String doCreate(CategorySaveDTO form, RedirectAttributes ra, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "category:manage");
        validateForm(form);

        Long id = categoryService.createCategory(form, user.getUserId());
        ra.addFlashAttribute("success", "分类已创建，等待审批通过后才可被文章选用");
        return "redirect:/category/detail/" + id;
    }

    @PostMapping("/update/{id}")
    public String doUpdate(@PathVariable("id") Long id, CategorySaveDTO form,
                           RedirectAttributes ra, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "category:manage");
        validateForm(form);

        categoryService.updateCategory(id, form, user.getUserId());
        ra.addFlashAttribute("success", "分类修改已提交审批，审批通过后生效");
        return "redirect:/category/detail/" + id;
    }

    /**
     * 提交启用 / 停用申请。
     *
     * <p>参数二选一：新页面传 {@code changeType}（3 启用 / 4 停用）；
     * 兼容旧页面传 {@code status}（2 启用 / 4 停用）。</p>
     */
    @PostMapping("/status/{id}")
    public String changeStatus(@PathVariable("id") Long id,
                               @RequestParam(value = "changeType", required = false) Integer changeType,
                               @RequestParam(value = "status", required = false) Integer status,
                               RedirectAttributes ra, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "category:manage");

        Integer targetType = changeType;
        if (targetType == null && status != null) {
            targetType = CategoryStatusEnum.isEnabled(status) ? 4 : 3;
        }
        if (targetType == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "缺少启停用类型");
        }

        categoryService.submitStatusChange(id, targetType, user.getUserId());
        ra.addFlashAttribute("success",
                targetType == 3 ? "已提交启用申请，等待审批" : "已提交停用申请，等待审批");
        return "redirect:/category/detail/" + id;
    }

    @PostMapping("/delete/{id}")
    public String delete(@PathVariable("id") Long id, RedirectAttributes ra, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "category:manage");

        categoryService.deleteCategory(id, user.getUserId());
        ra.addFlashAttribute("success", "已提交删除申请，等待审批通过后生效");
        return "redirect:/category/detail/" + id;
    }

    /** 审批通过。{@code logId} 是审批流水 ID，不是分类 ID。 */
    @PostMapping("/approve/{logId}")
    public String approve(@PathVariable("logId") Long logId,
                          @RequestParam(value = "categoryId", required = false) Long categoryId,
                          @RequestParam(value = "opinion", required = false) String opinion,
                          RedirectAttributes ra, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "category:audit");

        categoryAuditService.approve(logId, opinion, user.getUserId());
        ra.addFlashAttribute("success", "审批通过，变更已生效");
        // 通过删除申请后分类已不存在，统一回列表，避免跳到已删除的详情页。
        return "redirect:/category/list";
    }

    /** 审批驳回。意见必填，由 Service 兜底校验。 */
    @PostMapping("/reject/{logId}")
    public String reject(@PathVariable("logId") Long logId,
                         @RequestParam(value = "categoryId", required = false) Long categoryId,
                         @RequestParam(value = "opinion", required = false) String opinion,
                         RedirectAttributes ra, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "category:audit");

        categoryAuditService.reject(logId, opinion, user.getUserId());
        ra.addFlashAttribute("success", "已驳回，创建人可修改后重新提交");
        return categoryId == null ? "redirect:/category/list" : "redirect:/category/detail/" + categoryId;
    }

    // ==================================================================
    //  五、内部工具
    // ==================================================================

    private void validateForm(CategorySaveDTO form) {
        if (form == null || !StringUtils.hasText(form.getCategoryName())) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "分类名称不能为空");
        }
    }

    private LoginUser currentUser(HttpSession session) {
        Object attr = session.getAttribute(SessionConstant.LOGIN_USER);
        if (!(attr instanceof LoginUser)) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        return (LoginUser) attr;
    }

    private void require(LoginUser user, String permissionCode) {
        if (!user.hasPermission(permissionCode)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }
}
