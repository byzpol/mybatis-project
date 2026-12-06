package com.lab.cms.controller;

import com.lab.cms.annotation.OperLog;
import com.lab.cms.annotation.RequirePermission;
import com.lab.cms.base.BaseController;
import com.lab.cms.common.enums.OperType;
import com.lab.cms.common.result.PageResult;
import com.lab.cms.common.result.Result;
import com.lab.cms.dto.CategoryQueryDTO;
import com.lab.cms.dto.CategorySaveDTO;
import com.lab.cms.dto.CategorySortItem;
import com.lab.cms.dto.CategoryStatusDTO;
import com.lab.cms.service.CategoryService;
import com.lab.cms.vo.CategoryTreeVO;
import com.lab.cms.vo.CategoryVO;
import org.springframework.beans.factory.annotation.Autowired;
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
 * 分类接口。<b>共 11 个端点</b>（4 个写申请 + 1 个排序 + 6 个读）。
 *
 * <h3>阶段 3-F：并入 B 的 4 个端点，删掉 A 的 1 个</h3>
 * <p>新增 {@code GET /children}、{@code GET /subtree/{rootId}}、
 * {@code POST /search}、{@code POST /status}；
 * 删除 {@code PUT /{id}/status}（它绕过审批，理由见 {@code submitStatus}）。
 *
 * <h3>本类只做四件事</h3>
 * <p>收参 → {@code @Valid} 校验 → 调 Service → 封装 {@code Result}。
 * 全类<b>没有一处 if 业务判断</b>：没有"父级是不是二级"（在 Service），
 * 没有"有没有子分类"（在 Service），没有"同级重名"（在 Service）。
 * <p>这条约束与 {@code ArticleController} 一致，理由也一致：
 * 业务规则写在 Controller 里，别的入口（定时任务、别的 Service）就绕过了它。
 *
 * <h3>权限码全部来自库表 {@code sys_permission}，不是契约草稿</h3>
 * <ul>
 *   <li>读（列表 / 树 / 详情 / 子节点 / 子树 / 条件查询）→ {@code category:view}（四个角色都有）</li>
 *   <li>写（新建 / 编辑 / 启停申请 / 删除）→ {@code category:manage}；
 *       <b>启停申请是 {@code category:audit}</b>（"申请"不是"管理"，见 {@code submitStatus}）</li>
 *   <li>排序 → {@code category:manage}</li>
 * </ul>
 * <p>⚠️ 阶段 3-F 之前 {@code category:audit} 在本类<b>没有</b>接口使用
 * （只有 {@code CategoryAuditController} 用），当时的注释把它记成"有码无接口"。
 * 现在 {@code POST /status} 用上了它，那条记录已作废。
 *
 * <h3>⚠️ {@code GET /tree} 与 {@code GET /{id}} 的路径歧义</h3>
 * <p>两者都是 {@code GET /api/v1/categories/} 下的一段路径。
 * Spring 的路径匹配<b>优先精确匹配</b>（literal 段优先于 URI 变量段），
 * 所以 {@code /categories/tree} 一定命中本类的 {@link #listTree()}，
 * 不会被 {@link #getCategory(Long)} 抢走 —— 这一点不需要额外配置，
 * 但要知道它成立，否则会误以为"tree 会被当成 id=tree 去查库"。
 * （顺带：{@code tree} 也无法被解析成 {@code Long}，真走错会得到 400 而不是空数据。）
 * <p>{@code /categories/children} 同理。
 */
@RestController
@RequestMapping("/api/v1/categories")
public class CategoryController extends BaseController {

    @Autowired
    private CategoryService categoryService;

    /**
     * 分类分页列表。{@code GET /api/v1/categories}，权限 {@code category:view}。
     *
     * <p>参数：{@code page / size / sortField / sortOrder} +
     * {@code categoryName / categoryCode / parentId / status / isLeaf}（全部可选）。
     * <p>⚠️ {@code parentId=0} 是<b>有意义的筛选值</b>（只看顶级分类），
     * 与"不传"（看全部）不同。
     * <p>⚠️ {@code sortField} 传 {@code sortNo}（不是 {@code sort}），后端会映射到列 {@code sort_no}。
     *
     * <p>⚠️ <b>不加 {@code @OperLog}</b>：查询类接口不记操作日志。
     * 这是全项目口径（文章域从 S11 起就是这么定的），
     * 原因是列表页翻一页就是一条日志，{@code sys_oper_log} 会被淹掉，
     * 真正需要追责的写操作反而查不到。
     */
    @GetMapping
    @RequirePermission("category:view")
    public Result<PageResult<CategoryVO>> pageCategories(CategoryQueryDTO query) {
        return Result.success(categoryService.pageCategories(query));
    }

    /**
     * 分类树（两级）。{@code GET /api/v1/categories/tree}，权限 {@code category:view}。
     *
     * <p>为什么单独一个接口而不是"前端拿列表自己拼树"：前端要拼树就得把
     * <b>全部分类</b>拉下来（绕过分页），而且拼接逻辑要在每个用到分类树的地方
     * 各写一遍（文章编辑的级联选择、分类管理页、报表筛选项）。
     * 服务端一次组装好，前端只负责渲染。
     *
     * <p>⚠️ 不加 {@code @OperLog}（查询接口）。
     */
    @GetMapping("/tree")
    @RequirePermission("category:view")
    public Result<List<CategoryTreeVO>> listTree() {
        return Result.success(categoryService.listTree());
    }

    /**
     * 懒加载某父节点的<b>直接</b>子节点（不递归）。
     * {@code GET /api/v1/categories/children?parentId=1}，权限 {@code category:view}。
     *
     * <p>来源：B 的 {@code GET /api/category/children}。
     *
     * <p>⚠️ {@code parentId} <b>不传时按 0 处理</b>（查顶级分类），而不是"查全部"。
     * 若按"不筛"处理，前端展开根层会拿到整棵树的所有节点并摊平渲染。
     * <p>⚠️ {@code parentId} 允许缺省，是因为 ElTree 之类的组件在
     * 首次加载根层时往往不带参数。<b>不想传参数的人得到根层</b>，符合直觉。
     */
    @GetMapping("/children")
    @RequirePermission("category:view")
    public Result<List<CategoryVO>> listChildren(
            @RequestParam(value = "parentId", required = false) Long parentId) {
        return Result.success(categoryService.listChildren(parentId));
    }

    /**
     * 查询以 {@code rootId} 为根的子树。
     * {@code GET /api/v1/categories/subtree/11}，权限 {@code category:view}。
     *
     * <p>来源：B 的 {@code GET /api/category/subtree/{rootId}}。
     *
     * <p>⚠️ 与 {@code /tree} 的区别：{@code /tree} 从<b>全部分类的根</b>开始，
     * {@code /subtree/{rootId}} 从指定节点开始。后者用于"只渲染某一棵子树"
     * （例如右侧详情区只显示当前选中的一级分类下面的内容）。
     *
     * <p>⚠️ {@code rootId} 不存在时返回<b>空数组</b>而不是 12001：
     * 这是 B 的原始契约。前端拿到空数组展示空态即可，与"分类被删了"是同一处理。
     */
    @GetMapping("/subtree/{rootId}")
    @RequirePermission("category:view")
    public Result<List<CategoryTreeVO>> subtree(@PathVariable("rootId") Long rootId) {
        return Result.success(categoryService.subtree(rootId));
    }

    /**
     * 分类详情。{@code GET /api/v1/categories/{id}}，权限 {@code category:view}。
     *
     * <p>⚠️ id 不存在时返回 <b>12001</b>（HTTP 保持 200）——
     * 与全项目口径一致：10xxx/12xxx 段业务码走"HTTP 200 + body 带码"，
     * 前端拦截器统一读 {@code code}。
     */
    @GetMapping("/{id}")
    @RequirePermission("category:view")
    public Result<CategoryVO> getCategory(@PathVariable("id") Long id) {
        return Result.success(categoryService.getCategory(id));
    }

    /**
     * 多维筛选查询（<b>不分页</b>，返回全部命中行）。
     * {@code GET /api/v1/categories/search}，权限 {@code category:view}。
     *
     * <h3>⚠️ 阶段 3-F：B 原来用 {@code POST}，这里<b>改成 GET</b></h3>
     * <p>B 的原始设计是 {@code POST /api/category/search} + JSON body。
     * 改 GET 的理由不是"REST 更好看"，而是本工程有一条<b>被测试钉死的硬规则</b>：
     * {@code ApiPermissionCoverageTest} 断言"非 GET 的接口必须有 {@code @OperLog}"，
     * 同时又断言"读接口不许有 {@code @OperLog}"（避免日志查询自我放大）。
     * 一个"POST 的读接口"两条都过不去 —— 要么给它记日志（查询刷爆
     * {@code sys_oper_log}），要么放宽那条断言（把一个有价值的护栏打掉）。
     * <p>改 GET 之后两条规则都成立，且语义本来就是"查询"。
     *
     * <h3>筛选条件的传法</h3>
     * <p>{@code GET /api/v1/categories/search?categoryName=技术&status=2&parentId=0}。
     * Spring 把查询串直接绑到 {@link CategoryQueryDTO}（无需注解）——
     * 这是它和"绑定 JSON body"唯一的行为差异：<b>不能传嵌套结构</b>。
     * 本 DTO 全是扁平字段，不受影响。
     *
     * <h3>⚠️ 查询串里的 {@code page / size / sortField} 会被<b>忽略</b></h3>
     * <p>{@link CategoryQueryDTO} 继承了 {@code PageQuery}，所以那些参数能传进来，
     * 但本接口不分页。真正需要分页时用 {@code GET /categories}。
     */
    @GetMapping("/search")
    @RequirePermission("category:view")
    public Result<List<CategoryVO>> search(CategoryQueryDTO query) {
        return Result.success(categoryService.search(query));
    }

    /**
     * 新建分类。{@code POST /api/v1/categories}，权限 {@code category:manage}。
     *
     * <p>请求体：{@code {"categoryCode":"TECH_BE","categoryName":"...","parentId":1,"sortNo":10,"description":"..."}}。
     * <p>⚠️ 请求体里<b>没有</b> {@code level} / {@code status} / {@code isLeaf} ——
     * 这三个由 Service 决定，不接受入参（防批量赋值）。
     * <p>⚠️ {@code categoryCode} 可省略，不传时后端自动生成。
     *
     * <p><b>幂等性：否。</b>每调一次多一个分类。这与文章草稿的选择一致：
     * 连点两次得到两个分类，而不是第二次静默覆盖第一个 ——
     * 后者会让用户以为"点了没反应"。
     *
     * <p>{@code @OperLog} 保持默认记录参数：分类的字段都很短，
     * 不存在撑爆 {@code request_param} 的风险（对比文章草稿正文是 LONGTEXT，
     * 那里显式写了 {@code saveParams = false}）。
     */
    @PostMapping
    @RequirePermission("category:manage")
    @OperLog(module = "分类管理", type = OperType.CREATE, desc = "新建分类")
    public Result<Long> createCategory(@RequestBody @Valid CategorySaveDTO dto) {
        Long id = categoryService.createCategory(dto, requireCurrentUserId());
        return Result.success("分类创建申请已提交，等待审批", id);
    }

    /**
     * <b>提交</b>分类编辑<b>申请</b>（不立即生效，等审批）。
     * {@code PUT /api/v1/categories/{id}}，权限 {@code category:manage}。
     *
     * <p>⚠️ 阶段 3-F 起本接口<b>不改库</b>，只写一条待审批流水。
     * 返回 200 只代表"申请已受理"，不代表"已生效"——
     * 前端应当提示"已提交，等待审批"而不是"保存成功"。
     *
     * <p>⚠️ 请求体里若带了与库里不同的 {@code parentId}，会返回 <b>400</b>
     * 而不是静默忽略 —— 理由见 {@code CategoryServiceImpl#updateCategory}。
     * <p>⚠️ 该分类若已有一条待审批单，返回 <b>409</b>（见 {@code requireNoPendingApply}）。
     * <p>用 {@code PUT /{id}} 而不是 {@code POST /{id}/edit}：URL 表达的是
     * "这个分类的目标状态"，与是否走审批无关 —— 审批是实现约束，不该进 URL。
     */
    @PutMapping("/{id}")
    @RequirePermission("category:manage")
    @OperLog(module = "分类管理", type = OperType.UPDATE, desc = "提交分类编辑申请")
    public Result<Void> updateCategory(@PathVariable("id") Long id,
                                       @RequestBody @Valid CategorySaveDTO dto) {
        categoryService.updateCategory(id, dto, requireCurrentUserId());
        return Result.<Void>success("编辑申请已提交，等待审批", null);
    }

    /**
     * 提交启用 / 停用<b>申请</b>（走审批，不直接改状态）。
     * {@code POST /api/v1/categories/status}，权限 {@code category:audit}。
     *
     * <p>请求体：{@code {"id":12,"changeType":4}}（<b>3 启用 / 4 停用</b>）。
     *
     * <h3>⚠️ 阶段 3-F：本接口取代了原来的 {@code PUT /{id}/status}</h3>
     * <p>原来那个端点<b>直接</b>把 {@code status} 改成 2 或 4。删掉它的理由：
     * <ol>
     *   <li><b>绕过审批</b>：只挡住"待审批 → 直接启用"一个洞，但"已停用 → 直接启用"
     *       照样能过，改完不会留下"谁批的"这条记录；</li>
     *   <li><b>与 {@code POST /status} 并存等于两条路</b>：前端不知道该调哪个，
     *       审计上也无法区分"管理员直接开的"和"审批通过的"。</li>
     * </ol>
     * <p>现在只有一个入口：<b>提申请 → 有 {@code category:audit} 权限的人批</b>。
     *
     * <p>⚠️ 权限码是 {@code category:audit} 而不是 {@code category:manage}：
     * "我想启用这个分类"是<b>申请</b>，不是"管理"。用 manage 会让任何编辑
     * 都能提交启停申请，而库里四个角色里只有主编和管理员有 audit。
     *
     * <p>⚠️ {@code OperType} 用 {@code AUDIT}：这条日志记的是"提交了一次启停申请"，
     * 按 {@code MODULE=分类管理} + {@code ACTION=AUDIT} 能在日志页筛出全部申请动作。
     */
    @PostMapping("/status")
    @RequirePermission("category:audit")
    @OperLog(module = "分类管理", type = OperType.AUDIT, desc = "提交分类启停申请")
    public Result<Void> submitStatus(@RequestBody @Valid CategoryStatusDTO dto) {
        categoryService.submitStatusChange(dto.getId(), dto.getChangeType(), requireCurrentUserId());
        return Result.<Void>success("启停申请已提交，等待审批", null);
    }

    /**
     * 批量保存排序（拖拽后一次性提交）。
     * {@code PUT /api/v1/categories/sort}，权限 {@code category:manage}。
     *
     * <p>来源：B 的 {@code CategoryController#batchSort}，路径改为本工程的
     * {@code /categories/sort}（B 原来也是 {@code /sort}，只是前缀不同）。
     *
     * <p>请求体是一个<b>数组</b>而不是对象：
     * <pre>
     * [ {"id":12,"sortNo":1}, {"id":11,"sortNo":2} ]
     * </pre>
     * <p>⚠️ 前端要在<b>一次</b>提交里带上整组被影响的节点。只提交被拖动的那一个，
     * 其余节点的 sortNo 不变，会出现"两个节点 sortNo 相同"，
     * 翻页/渲染顺序就变得不确定（MySQL 不保证相等值的返回顺序）。
     *
     * <p>⚠️ 不加 {@code @Valid} 到 {@code List} 上：Spring MVC 对集合类型的
     * {@code @Valid} 不会逐个元素校验（要 {@code @Validated} + 方法级校验才行）。
     * 这里靠 Service 里的"空列表报错"和"逐条判影响行数"兜住，
     * 比挂一个看起来生效、实际不生效的注解更诚实。
     */
    @PutMapping("/sort")
    @RequirePermission("category:manage")
    @OperLog(module = "分类管理", type = OperType.UPDATE, desc = "分类批量排序")
    public Result<Void> batchSort(@RequestBody List<CategorySortItem> items) {
        categoryService.batchUpdateSort(items, requireCurrentUserId());
        return Result.<Void>success("排序已保存", null);
    }

    /**
     * <b>提交</b>删除分类<b>申请</b>（不立即删除，等审批）。
     * {@code DELETE /api/v1/categories/{id}}，权限 {@code category:manage}。
     *
     * <p>⚠️ 两道保护仍在<b>提交时</b>校验：有子分类 → 12002；有文章引用 → 12003。
     * <b>不级联删除</b>（见 {@code CategoryServiceImpl#deleteCategory}）。
     * <p>⚠️ 真正的逻辑删除发生在 {@code CategoryAuditService#approve}，
     * 那里会用 Wrapper <b>显式补 {@code update_by} / {@code update_time}</b> ——
     * MP 的 {@code deleteById} 生成的 SET 里只有 {@code deleted = 1}，
     * 那样在库里看不出是谁删的。
     * <p>⚠️ 该分类若已有一条待审批单，返回 <b>409</b>。
     */
    @DeleteMapping("/{id}")
    @RequirePermission("category:manage")
    @OperLog(module = "分类管理", type = OperType.DELETE, desc = "提交分类删除申请")
    public Result<Void> deleteCategory(@PathVariable("id") Long id) {
        categoryService.deleteCategory(id, requireCurrentUserId());
        return Result.<Void>success("删除申请已提交，等待审批", null);
    }
}
