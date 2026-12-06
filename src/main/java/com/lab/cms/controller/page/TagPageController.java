package com.lab.cms.controller.page;

import com.lab.cms.common.constant.LoginUser;
import com.lab.cms.common.constant.SessionConstant;
import com.lab.cms.common.exception.BusinessException;
import com.lab.cms.common.exception.ErrorCode;
import com.lab.cms.dto.TagQueryDTO;
import com.lab.cms.dto.TagSaveDTO;
import com.lab.cms.service.TagService;
import com.lab.cms.vo.TagVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import javax.servlet.http.HttpSession;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * 标签域页面控制器（服务端渲染）。
 *
 * <p><b>标签与分类的区别（答辩常被问）</b></p>
 * <pre>
 *   分类：一个文章只能挂 1 个，有层级（两级），有审批流程，是"目录"
 *   标签：一个文章可以挂多个，无层级，无审批，是"检索维度"
 * </pre>
 * 因此标签页比分类页简单得多：没有审批状态、没有父子关系，
 * 只有"用了几次（useCount）"这一个需要注意的字段。
 *
 * <p><b>⚠️ 权限码复用分类域</b></p>
 * <p>库表里<b>没有</b> {@code tag:view} / {@code tag:manage} 这类码
 * （{@code sys_permission} 只有 20 条，没有标签专属的）。
 * 接口侧 {@code TagController} 用的是 {@code category:view} / {@code category:manage}，
 * 本类沿用同一套 —— 这样"菜单能看见但接口 403"的错位不会发生。
 * 这是一个有意的取舍：标签和分类在业务上都属于"内容目录维护"，
 * 由同一个人维护；新增两个权限码只会让权限表更长、讲起来更绕。
 */
@Controller
@RequestMapping("/tag")
public class TagPageController {

    @Autowired
    private TagService tagService;

    // ==================================================================
    //  一、列表
    // ==================================================================

    /**
     * 标签列表。
     *
     * <p>顶部带一个内联的"新建标签"表单 —— 标签只有一个字段（名称），
     * 为它单独开一个新建页属于过度设计：点进去、填一个词、点保存、跳回来，
     * 四步做一件一步能做完的事。
     */
    @GetMapping("/list")
    public String list(TagQueryDTO query, Model model, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "category:view");

        model.addAttribute("pageData", tagService.pageTags(query));
        model.addAttribute("query", query);
        model.addAttribute("canManage", user.hasPermission("category:manage"));

        model.addAttribute("activeMenu", "tag-list");
        model.addAttribute("pageTitle", "标签管理");
        return "tag/list";
    }

    /** 改名页。标签只有名称一个字段，这里单独一页只为"改得清楚"。 */
    @GetMapping("/edit/{id}")
    public String editForm(@PathVariable("id") Long id, Model model, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "category:manage");

        TagVO tag = tagService.getTag(id);
        TagSaveDTO form = new TagSaveDTO();
        form.setTagName(tag.getTagName());

        model.addAttribute("form", form);
        model.addAttribute("tag", tag);
        model.addAttribute("activeMenu", "tag-list");
        model.addAttribute("pageTitle", "重命名标签");
        return "tag/edit";
    }

    // ==================================================================
    //  二、写操作（全部 PRG）
    // ==================================================================

    /**
     * 新建标签。
     *
     * <p>⚠️ 这里 catch {@code BusinessException} 转成 flash 提示，而不是让它冒到
     * {@code PageExceptionAdvice} 渲染 biz 错误页 —— 标签名重名（12007）是最常见的失败，
     * 而错误页是个"死胡同"：用户得自己点回列表、重新输一遍。
     * 回列表 + 顶部红条，输入框还在原地，改一个字就能再提交。
     */
    @PostMapping("/create")
    public String create(TagSaveDTO form, RedirectAttributes ra, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "category:manage");
        validateName(form);

        try {
            tagService.createTag(form, user.getUserId());
            ra.addFlashAttribute("success", "标签「" + form.getTagName().trim() + "」已创建");
            // ⚠️ 建完必须带 tagName 回到列表：
            //    标签列表默认按"热度倒序"（use_count DESC, id DESC），新标签 use_count = 0，
            //    一定排在最后一页。若直接回 /tag/list，用户看不到自己刚建的东西，
            //    第一反应是"没建成"，然后重复提交 —— 实测踩过这个坑。
            return "redirect:/tag/list?tagName="
                    + URLEncoder.encode(form.getTagName().trim(), StandardCharsets.UTF_8);
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
            ra.addFlashAttribute("draftTagName", form.getTagName());
        }
        // 失败回不带筛选的列表：让他看到完整清单，也能看到到底是哪个名字撞了
        return "redirect:/tag/list";
    }

    /** 重命名（失败回编辑页带红条，理由同 {@link #create}）。 */
    @PostMapping("/update/{id}")
    public String update(@PathVariable("id") Long id, TagSaveDTO form,
                         RedirectAttributes ra, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "category:manage");
        validateName(form);

        try {
            tagService.updateTag(id, form, user.getUserId());
            ra.addFlashAttribute("success", "标签已重命名");
            // 同样带筛选回列表，否则改完的那个标签可能不在第一页
            return "redirect:/tag/list?tagName="
                    + URLEncoder.encode(form.getTagName().trim(), StandardCharsets.UTF_8);
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
            return "redirect:/tag/edit/" + id;
        }
    }

    /**
     * 删除标签。
     *
     * <p>⚠️ 仍被文章引用时 Service 会抛 12003 并给出"被 N 篇文章引用"的提示，
     * 由 {@code PageExceptionAdvice} 渲染到 biz 错误页。
     * 这里<b>不</b>提前查一遍引用数：查了也会在并发下失效，纯属多一次查询。
     */
    @PostMapping("/delete/{id}")
    public String delete(@PathVariable("id") Long id, RedirectAttributes ra, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "category:manage");

        tagService.deleteTag(id, user.getUserId());
        ra.addFlashAttribute("success", "标签已删除");
        return "redirect:/tag/list";
    }

    // ==================================================================
    //  三、内部工具
    // ==================================================================

    /** 名称非空校验（手写，理由同 {@code CategoryPageController#validateForm}）。 */
    private void validateName(TagSaveDTO form) {
        if (form == null || !StringUtils.hasText(form.getTagName())) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "标签名称不能为空");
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
