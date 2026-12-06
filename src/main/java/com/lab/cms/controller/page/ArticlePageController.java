package com.lab.cms.controller.page;

import com.lab.cms.common.constant.LoginUser;
import com.lab.cms.common.constant.SessionConstant;
import com.lab.cms.common.enums.ArticleStatus;
import com.lab.cms.common.enums.CategoryStatusEnum;
import com.lab.cms.common.exception.BusinessException;
import com.lab.cms.common.exception.ErrorCode;
import com.lab.cms.dto.ArticleAuditDTO;
import com.lab.cms.dto.CmsArticleQueryDTO;
import com.lab.cms.dto.CmsArticleSaveDTO;
import com.lab.cms.service.ArticleService;
import com.lab.cms.service.CategoryService;
import com.lab.cms.vo.CmsArticleDetailVO;
import com.lab.cms.vo.CmsArticleVO;
import com.lab.cms.vo.CategoryTreeVO;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import javax.servlet.http.HttpSession;
import java.util.ArrayList;
import java.util.List;

/**
 * 文章域页面控制器（服务端渲染）。
 *
 * <p>覆盖文章全生命周期的页面入口：列表 / 我的文章 / 审核中心 / 新建 / 编辑 / 详情，
 * 以及 8 个状态流转动作（提交、审核、发布、撤回、下架、归档、删除、更新）。
 *
 * <p><b>⚠️ 两类路由的命名必须区分开</b></p>
 * <pre>
 *   页面：  GET  /article/list            返回 JSP 视图
 *   动作：  POST /article/submit/{id}     处理完 302 回列表（PRG）
 *   接口：  GET  /api/v1/articles         返回 JSON（另一个 Controller，保持不变）
 * </pre>
 * 页面与接口的路径前缀不同（{@code /article} vs {@code /api/v1/articles}），
 * 因此不存在映射冲突；但业务规则必须共用同一个 Service —— 这是本类的核心约束。
 *
 * <p><b>⚠️ 为什么所有写操作都用 POST + 重定向（PRG 模式）</b></p>
 * <p>PRG = Post-Redirect-Get：
 * <pre>
 *   用户点"提交审核" → POST /article/submit/3 → 302 → GET /article/list
 * </pre>
 * <p>如果直接在 POST 里渲染列表页（不重定向），用户按 F5 会**重复提交**一次表单，
 * 第二次可能因为状态已变而报错，观感极差。
 * 重定向后 F5 只是重新 GET 列表，天然幂等。
 *
 * <p><b>⚠️ 为什么每个方法都要自己 {@code require(...)} 一次权限</b></p>
 * <p>接口侧的权限靠 {@code PermissionAspect} 读方法上的 {@code @RequirePermission}，
 * 但那套注解是为 {@code @RestController} 设计的（切点匹配 {@code com.lab.cms.controller} 包）。
 * 页面 Controller 在 {@code controller.page} 子包，且返回的是视图不是 JSON，
 * 因此这里显式调用 {@code LoginUser#hasPermission} —— 与接口侧用的是同一份权限码，
 * 不会出现"接口拦得住、页面漏过去"的错位。
 *
 * <p><b>⚠️ 数据可见范围（水平权限）在 Controller 层收口</b></p>
 * <p>{@code ArticleService#pageArticles} 本身**不做**数据权限过滤，
 * 完全按传入的 authorId 查。因此：
 * <ul>
 *   <li>{@code /article/list}：有 {@code article:audit} 的人看全站，其他人强制只看自己</li>
 *   <li>{@code /article/mine}：无论什么角色，一律强制 authorId = 自己</li>
 * </ul>
 * 这个规则必须写在服务端 —— Vue 版是前端自己带 authorId，URL 一改就能越权，
 * 服务端渲染下更不能沿用那种做法。
 */
@Controller
@RequestMapping("/article")
public class ArticlePageController {

    @Autowired
    private ArticleService articleService;

    @Autowired
    private CategoryService categoryService;

    // ==================================================================
    //  一、列表类页面
    // ==================================================================

    /**
     * 文章管理（全站，按条件筛选）。
     *
     * <p>权限 {@code article:view}。没有 {@code article:audit} 的投稿人
     * 会被强制限定为"只看自己的"，与"我的文章"页效果一致 ——
     * 这样即使他手动把 URL 改成 /article/list，也越不过去。
     *
     * @param query 查询条件（title / status / categoryId / page / size），由 query string 绑定
     */
    @GetMapping("/list")
    public String list(CmsArticleQueryDTO query, Model model, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "article:view");

        // 没有审核权 → 只能看自己的（覆盖前端可能传来的任何 authorId）
        if (!user.hasPermission("article:audit")) {
            query.setAuthorId(user.getUserId());
        }

        fillListModel(model, query, user, "article-list", "文章管理");
        return "article/list";
    }

    /**
     * 我的文章。
     *
     * <p>权限 {@code article:create}（能写才有"我的文章"这个概念）。
     * <b>永远</b>强制 authorId = 当前用户，不管 URL 里传了什么。
     */
    @GetMapping("/mine")
    public String mine(CmsArticleQueryDTO query, Model model, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "article:create");

        query.setAuthorId(user.getUserId());

        fillListModel(model, query, user, "article-mine", "我的文章");
        return "article/list";
    }

    /**
     * 审核中心。
     *
     * <p>权限 {@code article:audit}。
     *
     * <p><b>为什么用 tab 分开"待初审 / 待终审"，而不是一次查两个状态</b></p>
     * <p>{@code pageArticles} 只接受单个 status。要一次查两个状态，
     * 得给 QueryDTO 加 {@code statusList} 字段并改 Service —— 那是改主干。
     * 用 tab（默认 status=1，可切 status=2）既不动主干，
     * 又符合审核人的实际工作方式（先把初审清完，再处理终审）。
     *
     * @param status 只看 1（待编辑初审）或 2（待主编终审），传其他值一律回落到 1
     */
    @GetMapping("/audit")
    public String auditList(@RequestParam(value = "status", defaultValue = "1") Integer status,
                            CmsArticleQueryDTO query,
                            Model model,
                            HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "article:audit");

        // 值域收口：只允许 1 / 2，防止有人传 status=5 把审核中心当全站列表用
        int stage = (status != null && status == ArticleStatus.PENDING_CHIEF.getCode())
                ? ArticleStatus.PENDING_CHIEF.getCode()
                : ArticleStatus.PENDING_EDITOR.getCode();
        query.setStatus(stage);
        query.setAuthorId(null);   // 审核中心看全站，不受本人作者身份限制

        fillListModel(model, query, user, "article-audit", "审核中心");
        model.addAttribute("auditStage", stage);
        return "article/audit";
    }

    // ==================================================================
    //  二、表单类页面
    // ==================================================================

    /**
     * 新建文章页。
     *
     * <p>权限 {@code article:create}。
     */
    @GetMapping("/create")
    public String createPage(Model model, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "article:create");

        model.addAttribute("categories", enabledCategoryTree());
        model.addAttribute("isEdit", false);
        model.addAttribute("activeMenu", "article-create");
        model.addAttribute("pageTitle", "写新文章");
        return "article/edit";
    }

    /**
     * 编辑文章页。
     *
     * <p>权限 {@code article:update}。
     * 只允许编辑 {@code DRAFT(0)} 与 {@code REJECTED(4)} 两种状态 —— 其余状态
     * 由 Service 的状态机拒绝（这里提前判断只是为了给友好提示，不是唯一防线）。
     *
     * <p>⚠️ 归属校验交给 {@code updateDraft} 在保存时做；
     * 但"能不能打开编辑页"也要挡一道，否则别人能打开你的草稿看到正文。
     */
    @GetMapping("/edit/{id}")
    public String editPage(@PathVariable("id") Long id, Model model, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "article:update");

        CmsArticleDetailVO article = articleService.getDetail(id);

        // 归属：只有作者本人能编辑（与 updateDraft 的 11003 口径一致）
        if (!user.getUserId().equals(article.getAuthorId())) {
            throw new BusinessException(ErrorCode.ARTICLE_NOT_OWNER);
        }
        // 状态：只有草稿与已驳回可编辑
        Integer st = article.getStatus();
        if (st == null || (st != ArticleStatus.DRAFT.getCode()
                && st != ArticleStatus.REJECTED.getCode())) {
            throw new BusinessException(ErrorCode.ARTICLE_STATUS_ILLEGAL,
                    "当前状态为「" + article.getStatusDesc() + "」，不可编辑");
        }

        model.addAttribute("article", article);
        model.addAttribute("categories", treeWithCurrent(article.getCategoryId()));
        model.addAttribute("isEdit", true);
        model.addAttribute("activeMenu", "article-mine");
        model.addAttribute("pageTitle", "编辑文章");
        return "article/edit";
    }

    // ==================================================================
    //  三、详情页
    // ==================================================================

    /**
     * 文章详情。
     *
     * <p>权限 {@code article:view}。页面按当前用户的能力渲染操作按钮：
     * 没权限的按钮直接不出现，而不是"出现但点了报错" ——
     * 答辩演示时这一点很直观：换个账号登录，按钮就变了。
     */
    @GetMapping("/detail/{id}")
    public String detail(@PathVariable("id") Long id, Model model, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "article:view");

        CmsArticleDetailVO article = articleService.getDetail(id);
        boolean owner = user.getUserId().equals(article.getAuthorId());
        Integer st = article.getStatus() == null ? -1 : article.getStatus();

        // ---- 按钮可用性。规则与 Service 里的校验一一对应，不多不少 ----
        // 可编辑 / 可提交 / 可删除 / 可撤回：既要状态对，也要是本人
        model.addAttribute("canEdit", owner
                && (st == ArticleStatus.DRAFT.getCode() || st == ArticleStatus.REJECTED.getCode())
                && user.hasPermission("article:update"));

        model.addAttribute("canSubmit", owner
                && (st == ArticleStatus.DRAFT.getCode() || st == ArticleStatus.REJECTED.getCode())
                && user.hasPermission("article:submit"));

        model.addAttribute("canDelete", owner
                && (st == ArticleStatus.DRAFT.getCode() || st == ArticleStatus.REJECTED.getCode())
                && user.hasPermission("article:delete"));

        // 可审核：状态在审核环节 + 有审核权 + 不是自己的稿（11004）
        model.addAttribute("canAudit",
                (st == ArticleStatus.PENDING_EDITOR.getCode() || st == ArticleStatus.PENDING_CHIEF.getCode())
                        && user.hasPermission("article:audit")
                        && !owner);

        // 可发布：审核通过 / 已撤回 + 发布权（不校验归属，发布是主编职能）
        model.addAttribute("canPublish",
                (st == ArticleStatus.APPROVED.getCode() || st == ArticleStatus.WITHDRAWN.getCode())
                        && user.hasPermission("article:publish"));

        // 可撤回：已发布 + 撤回权 + 本人
        model.addAttribute("canWithdraw",
                st == ArticleStatus.PUBLISHED.getCode()
                        && owner
                        && user.hasPermission("article:withdraw"));

        // 可下架：已发布 + 管理权（不校验归属）
        model.addAttribute("canOffline",
                st == ArticleStatus.PUBLISHED.getCode()
                        && user.hasPermission("article:manage"));

        // 可归档：已撤回 / 已下架 + 管理权
        model.addAttribute("canArchive",
                (st == ArticleStatus.WITHDRAWN.getCode() || st == ArticleStatus.OFFLINE.getCode())
                        && user.hasPermission("article:manage"));

        model.addAttribute("article", article);
        model.addAttribute("auditLogs", article.getAuditLogs());
        // 版本历史：每次改稿都会留一份快照（CmsArticleVersion）。
        // 可见范围与正文一致（article:view）—— 快照里就是这篇文章的旧正文，
        // 能看现在的人本来就能看过去。能不能"回滚"才是权限问题，见 JSP 里的 canEdit。
        model.addAttribute("versions", articleService.listVersions(id));
        model.addAttribute("activeMenu", owner ? "article-mine" : "article-list");
        model.addAttribute("pageTitle", "文章详情");
        return "article/detail";
    }

    // ==================================================================
    //  四、写操作（全部 POST + 重定向）
    // ==================================================================

    /**
     * 保存新草稿。
     *
     * <p>成功后重定向到"编辑页"而不是列表页：
     * 用户刚写完标题和正文，多半还要接着改；
     * 而且新建接口每调一次就多一篇文章，必须立刻离开"新建"表单页，
     * 否则 F5 会连出多篇草稿。
     */
    @PostMapping("/save")
    public String save(CmsArticleSaveDTO dto, RedirectAttributes ra, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "article:create");

        Long id = articleService.saveDraft(dto, user.getUserId());
        ra.addFlashAttribute("success", "草稿已保存");
        return "redirect:/article/edit/" + id;
    }

    /**
     * 更新草稿。
     */
    @PostMapping("/update/{id}")
    public String update(@PathVariable("id") Long id,
                         CmsArticleSaveDTO dto,
                         RedirectAttributes ra,
                         HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "article:update");

        articleService.updateDraft(id, dto, user.getUserId());
        ra.addFlashAttribute("success", "草稿已保存");
        return "redirect:/article/edit/" + id;
    }

    /**
     * 提交审核：{@code DRAFT / REJECTED → PENDING_EDITOR}。
     */
    @PostMapping("/submit/{id}")
    public String submit(@PathVariable("id") Long id, RedirectAttributes ra, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "article:submit");

        articleService.submitForAudit(id, user.getUserId());
        ra.addFlashAttribute("success", "已提交初审");
        return "redirect:/article/detail/" + id;
    }

    /**
     * 审核（通过 / 驳回）。
     *
     * <p>环节（初审还是终审）由文章当前状态决定，页面不传。
     * 审核完回到审核中心，方便连续处理下一篇 —— 这是审核人的实际工作流。
     */
    @PostMapping("/audit/{id}")
    public String audit(@PathVariable("id") Long id,
                        @RequestParam("auditAction") Integer auditAction,
                        @RequestParam(value = "auditOpinion", required = false) String auditOpinion,
                        RedirectAttributes ra,
                        HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "article:audit");

        ArticleAuditDTO dto = new ArticleAuditDTO();
        dto.setAuditAction(auditAction);
        dto.setAuditOpinion(auditOpinion);

        articleService.audit(id, dto, user.getUserId());

        ra.addFlashAttribute("success",
                auditAction != null && auditAction == 2 ? "已驳回" : "审核通过");
        return "redirect:/article/audit";
    }

    /**
     * 立即发布。
     */
    @PostMapping("/publish/{id}")
    public String publish(@PathVariable("id") Long id, RedirectAttributes ra, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "article:publish");

        articleService.publishNow(id, user.getUserId());
        ra.addFlashAttribute("success", "文章已发布");
        return "redirect:/article/detail/" + id;
    }

    /**
     * 撤回：{@code PUBLISHED → WITHDRAWN}。
     */
    @PostMapping("/withdraw/{id}")
    public String withdraw(@PathVariable("id") Long id, RedirectAttributes ra, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "article:withdraw");

        articleService.withdraw(id, user.getUserId());
        ra.addFlashAttribute("success", "文章已撤回");
        return "redirect:/article/detail/" + id;
    }

    /**
     * 下架：{@code PUBLISHED → OFFLINE}。
     *
     * <p>下架原因必填（Service 会落进操作日志）。
     */
    @PostMapping("/offline/{id}")
    public String offline(@PathVariable("id") Long id,
                          @RequestParam("reason") String reason,
                          RedirectAttributes ra,
                          HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "article:manage");

        articleService.offline(id, user.getUserId(), reason);
        ra.addFlashAttribute("success", "文章已下架");
        return "redirect:/article/detail/" + id;
    }

    /**
     * 归档：{@code WITHDRAWN / OFFLINE → ARCHIVED}，终态。
     */
    @PostMapping("/archive/{id}")
    public String archive(@PathVariable("id") Long id, RedirectAttributes ra, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "article:manage");

        articleService.archive(id, user.getUserId());
        ra.addFlashAttribute("success", "文章已归档");
        return "redirect:/article/detail/" + id;
    }

    /**
     * 回滚到历史版本。
     *
     * <p>⚠️ 回滚<b>不改变文章状态</b>，只把某个旧快照的标题与正文写回当前稿。
     * 所以只在"可编辑"的状态（草稿 / 已驳回）下允许 ——
     * 已发布的文章回滚会直接改变线上内容，那是"发布新版本"而不是"改稿"，
     * 不在本项目的功能范围内（Service 侧会按状态机拒绝）。
     */
    @PostMapping("/rollback/{id}")
    public String rollback(@PathVariable("id") Long id,
                           @RequestParam("versionNo") Integer versionNo,
                           RedirectAttributes ra, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "article:update");

        articleService.rollbackVersion(id, versionNo, user.getUserId());
        ra.addFlashAttribute("success", "已回滚到第 " + versionNo + " 版");
        return "redirect:/article/detail/" + id;
    }

    /**
     * 删除（逻辑删除）。
     *
     * <p>只有草稿与已驳回可删（{@code ARTICLE_DRAFT_ONLY}）。
     * 删完必须回列表 —— 详情页已经不存在了。
     */
    @PostMapping("/delete/{id}")
    public String delete(@PathVariable("id") Long id, RedirectAttributes ra, HttpSession session) {
        LoginUser user = currentUser(session);
        require(user, "article:delete");

        articleService.deleteArticle(id, user.getUserId());
        ra.addFlashAttribute("success", "文章已删除");
        return "redirect:/article/list";
    }

    // ==================================================================
    //  五、内部工具方法
    // ==================================================================

    /**
     * 从 Session 取当前登录用户。
     *
     * <p>{@code LoginInterceptor} 已经挡掉了未登录请求，理论上这里不会拿到 null；
     * 但它是"第二道防线"：万一将来白名单被改错，这里抛 401 而不是往下 NPE。
     */
    private LoginUser currentUser(HttpSession session) {
        Object attr = session.getAttribute(SessionConstant.LOGIN_USER);
        if (!(attr instanceof LoginUser)) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        return (LoginUser) attr;
    }

    /**
     * 权限校验。不通过抛 403，由 {@link PageExceptionAdvice} 翻译成 403 页面。
     */
    private void require(LoginUser user, String permissionCode) {
        if (!user.hasPermission(permissionCode)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    /**
     * 三个列表页共用的 Model 装配。
     *
     * <p>抽出来是为了保证"分页、分类下拉、状态字典"三份数据在三个页面上口径一致 ——
     * 分开写很容易出现"某个页面忘了传 categories，下拉框是空的"这种低级问题。
     *
     * @param query       已由调用方处理好数据范围的查询条件
     * @param activeMenu  侧栏高亮 key
     * @param pageTitle   浏览器标题
     */
    private void fillListModel(Model model, CmsArticleQueryDTO query,
                               LoginUser user, String activeMenu, String pageTitle) {
        // normalize 在 Service 里也会做一次；这里提前做是为了让"回显的分页参数"
        // 与实际执行的查询一致（比如用户传 size=9999，回显时应该显示 100）
        query.normalize();

        model.addAttribute("pageData", articleService.pageArticles(query));
        model.addAttribute("query", query);
        // 列表筛选下拉只列"已生效且启用"的分类，与新建页保持一致：
        // 选一个待审批的分类去筛，结果必然是 0 条，属于无效选项。
        model.addAttribute("categories", enabledCategoryTree());
        model.addAttribute("statuses", ArticleStatus.values());
        model.addAttribute("activeMenu", activeMenu);
        model.addAttribute("pageTitle", pageTitle);
        model.addAttribute("canAudit", user.hasPermission("article:audit"));
        model.addAttribute("canCreate", user.hasPermission("article:create"));
    }

    /**
     * 编辑页的分类下拉：只列"已生效且启用"的分类，但必须把文章当前挂的那个补进去。
     *
     * <p><b>为什么必须补</b></p>
     * <pre>
     *   文章原本挂在分类 A 上 → 运营把 A 停用 → 作者打开编辑页
     *   → 下拉里没有 A → 浏览器默认选中第一项 B
     *   → 作者只改了个标题、一保存 → 文章的 categoryId 变成 B
     * </pre>
     * 这是一次<b>静默的数据损坏</b>：没有任何报错，作者也不会察觉。
     * 补一个"原分类"选项，至少让用户看到"这条文章原本属于哪个分类"。
     *
     * <p>补进来的节点直接放在根层 —— 它的父级可能同样已被过滤掉，
     * 挂到父级下会挂丢（{@code CategoryServiceImpl#listTree} 的"父节点找不到就提为根"同理）。
     */
    /**
     * 只保留 5 态里的“已启用”（status=2）分类。
     *
     * <p>V2 的 {@code CategoryService#listTree()} 不带 includeDisabled 参数，
     * 页面需要自己过滤；判断统一走 {@link CategoryStatusEnum#isEnabled(Integer)}，
     * 不在页面里写裸数字（1 在旧口径里是启用，在新口径里是待审批）。</p>
     */
    private List<CategoryTreeVO> enabledCategoryTree() {
        return filterEnabled(categoryService.listTree());
    }

    private List<CategoryTreeVO> filterEnabled(List<CategoryTreeVO> nodes) {
        if (nodes == null || nodes.isEmpty()) {
            return new ArrayList<>();
        }
        List<CategoryTreeVO> result = new ArrayList<>();
        for (CategoryTreeVO node : nodes) {
            if (!CategoryStatusEnum.isEnabled(node.getStatus())) {
                continue;
            }
            List<CategoryTreeVO> children = filterEnabled(node.getChildren());
            node.setChildren(children.isEmpty() ? null : children);
            result.add(node);
        }
        return result;
    }

    private List<CategoryTreeVO> treeWithCurrent(Long categoryId) {
        List<CategoryTreeVO> tree = enabledCategoryTree();
        if (categoryId == null || containsCategory(tree, categoryId)) {
            return tree;
        }
        CategoryTreeVO orphan = new CategoryTreeVO();
        BeanUtils.copyProperties(categoryService.getCategory(categoryId), orphan);

        List<CategoryTreeVO> withOrphan = new ArrayList<>(tree);
        withOrphan.add(orphan);
        return withOrphan;
    }

    /** 在分类树里递归找 id。 */
    private boolean containsCategory(List<CategoryTreeVO> nodes, Long id) {
        if (nodes == null || nodes.isEmpty()) {
            return false;
        }
        for (CategoryTreeVO node : nodes) {
            if (id.equals(node.getId())) {
                return true;
            }
            if (containsCategory(node.getChildren(), id)) {
                return true;
            }
        }
        return false;
    }
}

