package com.lab.cms.controller.page;

import com.lab.cms.common.constant.LoginUser;
import com.lab.cms.common.constant.SessionConstant;
import com.lab.cms.dto.CmsArticleQueryDTO;
import com.lab.cms.service.ArticleService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import javax.servlet.http.HttpSession;

/**
 * 首页概览（工作台）页面控制器。
 *
 * <p>登录成功后的落地页，用四个数字卡片让用户一眼看到"我现在有多少活"。
 *
 * <p><b>为什么统计要"按人分流"，而不是所有人都看全站</b></p>
 * <p>投稿人（ROLE_AUTHOR）只有 {@code article:view}，
 * 业务上只能看自己的稿子。如果首页给投稿人显示全站文章总数，
 * 等于把"系统里一共有多少内容"这个运营数据泄露给最底层的角色 ——
 * 虽然不算严重越权，但不符合最小可见原则。
 *
 * <p>分流规则：
 * <ul>
 *   <li>有 {@code article:audit} 的人（编辑 / 主编 / 管理员）→ 统计全站</li>
 *   <li>其他人（投稿人）→ 强制把 {@code authorId} 设成自己，只统计自己的</li>
 * </ul>
 *
 * <p><b>⚠️ 这里暴露了现有 Service 的一个设计前提</b></p>
 * <p>{@code ArticleService#pageArticles} <b>不做数据权限过滤</b>：
 * 它完全按 QueryDTO 的条件查，传了 authorId 就按作者过滤，没传就查全表。
 * 这意味着"谁能看谁的文章"这件事，责任在调用方（Controller）。
 * <p>Vue 版是前端自己带上 authorId 的 —— 这在服务端渲染下不能照搬，
 * 因为 URL 参数是用户可以直接改的。所以本类把 authorId 从"前端传什么就是什么"
 * 改成"由服务端根据登录人身份决定"，这才是安全的做法。
 * <p>（正文列表 {@code ArticlePageController} 里也是同一条规则，两处口径必须一致。）
 */
@Controller
public class HomePageController {

    @Autowired
    private ArticleService articleService;

    /**
     * 首页概览。
     *
     * <p>映射根路径 {@code /}。登录后 {@code redirect:/} 落到这里。
     */
    @GetMapping("/")
    public String dashboard(Model model, HttpSession session) {
        LoginUser user = (LoginUser) session.getAttribute(SessionConstant.LOGIN_USER);

        // 能审核的人看全站，不能审核的人只看自己 —— 见类注释
        boolean canAudit = user.hasPermission("article:audit");
        Long scopeAuthorId = canAudit ? null : user.getUserId();

        model.addAttribute("totalCount", countByStatus(null, scopeAuthorId));
        model.addAttribute("draftCount", countByStatus(0, scopeAuthorId));
        model.addAttribute("publishedCount", countByStatus(5, scopeAuthorId));

        // 待审 = 待编辑初审(1) + 待主编终审(2)。
        // 审核人关心的是"这两堆加起来有多少活等着我"，分开显示反而要心算。
        model.addAttribute("pendingCount",
                countByStatus(1, scopeAuthorId) + countByStatus(2, scopeAuthorId));

        model.addAttribute("canAudit", canAudit);
        model.addAttribute("activeMenu", "dashboard");
        model.addAttribute("pageTitle", "首页概览");
        return "dashboard";
    }

    /**
     * 按状态统计条数。
     *
     * <p>实现取巧但可靠：把 {@code size} 设为 1 只查一条记录，
     * 拿 {@code PageResult.total} 作为总数 —— 不额外写 count 语句，
     * 复用已有的分页查询（MP 的 {@code selectPage} 会自动发一条 count SQL）。
     *
     * <p>为什么不写一个专门的 count 接口：统计口径（哪些状态算"待审"）
     * 与列表查询的过滤条件必须完全一致，复用同一个方法能从结构上保证这一点；
     * 单独写 count 就有"两处条件写岔了"的风险。
     *
     * @param status   文章状态，null 表示不限制
     * @param authorId 作者 ID，null 表示全站
     */
    private long countByStatus(Integer status, Long authorId) {
        CmsArticleQueryDTO q = new CmsArticleQueryDTO();
        q.setStatus(status);
        q.setAuthorId(authorId);
        q.setPage(1);
        q.setSize(1);
        return articleService.pageArticles(q).getTotal();
    }
}
