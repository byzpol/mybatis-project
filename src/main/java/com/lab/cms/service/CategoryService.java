package com.lab.cms.service;

import com.lab.cms.base.BaseService;
import com.lab.cms.common.result.PageResult;
import com.lab.cms.dto.CategoryQueryDTO;
import com.lab.cms.dto.CategorySaveDTO;
import com.lab.cms.dto.CategorySortItem;
import com.lab.cms.entity.CmsCategory;
import com.lab.cms.vo.CategoryTreeVO;
import com.lab.cms.vo.CategoryVO;

import java.util.List;

/**
 * 分类管理服务。
 *
 * <h2>⚠️ 关于"这是谁的主责域"——先把话说清楚</h2>
 * <p>按项目分工，分类与标签属于<b>成员B</b>的域（错误码段位 {@code 12000~12999}
 * 在 {@code ErrorCode} 的类注释里就写着"成员B 扩充"）。
 * 本次（S24）由成员A 代为实现接口层，因为：
 * <ul>
 *   <li>表结构、错误码、权限码（{@code category:view/manage/audit}）在 S06/S18 就已就绪，
 *       属于"公共基础设施"的交付范围；</li>
 *   <li>前端路由 {@code /categories}、{@code /tags} 与对应权限码
 *       （见 {@code frontend/src/router/index.js}）也早就登记好了，
 *       但一直是 {@code Placeholder} 占位组件 —— 界面点得进去、数据拿不到；</li>
 *   <li>本服务<b>没有新增任何错误码</b>，只用 {@code ErrorCode} 里已有的
 *       {@code 12001~12008}，因此没有越界改别人的段位。</li>
 * </ul>
 * <p>这条口径会同步写进 {@code docs/AI应用记录.md} 与实测记录，
 * 不把"代做"说成"本来就是我做的"。
 *
 * <h2>业务规则（本接口的"判据"，逐条可在真机复现）</h2>
 * <ol>
 *   <li><b>三级分类</b>：{@code level} 由 {@code parentId} 推导，不接收入参。
 *       给第三级分类再挂子级 → 400。
 *       ⚠️ A 原本只做到两级，B 的分类域按库表设计支持三级，合并后取 3。</li>
 *   <li><b>同级不同名</b>：同一 {@code parentId} 下不得重名 → 12004。
 *       ⚠️ 注意"同级"这个限定：不同父级下可以有同名分类，
 *       因为 {@code uk} 在 {@code cms_category} 上<b>并不存在</b>
 *       （只有 {@code idx_cat_name} 普通索引）。</li>
 *   <li><b>删除保护</b>：有子分类 → 12002；有文章引用 → 12003。
 *       两者都<b>不</b>级联处理 —— 级联删除会让"删一个分类"变成不可预期的批量数据变更。</li>
 *   <li><b>停用保护</b>：停用前必须没有子分类，否则子分类仍可被文章选用，
 *       出现"父级已停用、子级还在用"的矛盾态。</li>
 *   <li><b>写操作统一走审批（先审后改）</b>：新建 / 编辑 / 删除 / 启停用
 *       都不直接改库，只写一条 {@code cms_category_audit_log}（待审批），
 *       由 {@code CategoryAuditService#approve} 生效、{@code reject} 丢弃。
 *       <p>⚠️ <b>唯一例外是排序</b>（{@link #batchUpdateSort}）—— 拖拽是纯 UI 动作，
 *       一次拖拽提交十几个节点，若每个都生成审批单，审批列表会被排序申请淹没。
 *       这一点与 B 的原始实现一致。
 *       <p>⚠️ 阶段 3-F 之前只有"新建"走审批，编辑/启停/删除直接生效，
 *       导致审批服务的 {@code UPDATE/DELETE/ENABLE/DISABLE} 四个分支是死代码，
 *       且"启停用"存在"直接改"和"提申请"两条路。现已统一。</li>
 *   <li><b>同一分类同时只能有一条待审批单</b>：有 pending 时再提交返回 409，
 *       否则两条流水各自持有过时快照，先批哪条都可能把后一条覆盖掉。</li>
 * </ol>
 */
public interface CategoryService extends BaseService<CmsCategory> {

    /** 分页查询分类（含各分类的文章数）。 */
    PageResult<CategoryVO> pageCategories(CategoryQueryDTO query);

    /**
     * 查询完整分类树（最多三级）。
     * <p>返回根节点列表；子级挂在父节点的 {@code children} 上。
     */
    List<CategoryTreeVO> listTree();

    /**
     * 懒加载某父节点的<b>直接</b>子节点（不递归）。
     *
     * <p>来源：B 的 {@code CategoryService#listChildren}。
     *
     * <h3>与 {@link #listTree()} 的分工</h3>
     * <p>树接口一次给全量，适合分类总数少（本项目几十条）的场景；
     * 子节点接口适合前端逐级展开（每展开一层发一次请求），
     * 分类量级上千时全量树会变慢，那时只有这条路径可用。
     * <p>两个都留着不是冗余：树的挂载逻辑在服务端，展开逻辑在客户端，
     * <b>哪一种更适合取决于前端怎么用</b>，服务端不该替前端做这个决定。
     *
     * @param parentId 父级 ID；{@code 0} 表示查顶级分类（不是"不筛选"）
     */
    List<CategoryVO> listChildren(Long parentId);

    /**
     * 查询以 {@code rootId} 为根的子树（含根自身）。
     *
     * <p>来源：B 的 {@code CategoryService#subtree}。
     *
     * <p>⚠️ 根节点不存在时返回<b>空列表</b>而不是报错 ——
     * "这棵子树是空的"与"这个分类不存在"对调用方来说是两种处理，
     * 但 B 的原始契约是返回空，保持它（前端拿到空列表展示空态即可）。
     */
    List<CategoryTreeVO> subtree(Long rootId);

    /**
     * 多维筛选查询（<b>不分页</b>，返回全部命中行）。
     *
     * <p>来源：B 的 {@code CategoryService#search}。
     *
     * <h3>⚠️ 与 {@link #pageCategories} 不是重复接口</h3>
     * <p>分页列表是给"分类管理页"用的（要翻页、要总数）；
     * 本方法是给"下拉选择、级联选择器、按条件捞一批 id"用的 ——
     * 那些场景要的是<b>完整结果集</b>，翻页反而要把多次请求的结果拼起来。
     * <p>两者共用同一套筛选条件（见实现类里的 {@code buildFilter}），
     * 不会出现"列表能筛出来的搜索筛不出来"。
     */
    List<CategoryVO> search(CategoryQueryDTO query);

    /** 按 id 查分类详情（含文章数与中文状态）。 */
    CategoryVO getCategory(Long id);

    /** 新建分类，返回新分类 ID。{@code categoryCode} 不传则自动生成。 */
    Long createCategory(CategorySaveDTO dto, Long operatorId);

    /** 编辑分类（编码 / 名称 / 排序 / 描述）。 */
    void updateCategory(Long id, CategorySaveDTO dto, Long operatorId);

    /**
     * 提交启用 / 停用<b>申请</b>（走审批，不直接改状态）。
     *
     * <p>来源：B 的 {@code CategoryService#submitStatusChange}。
     *
     * <p>⚠️ 本方法<b>不</b>改 {@code cms_category.status}，只写一条
     * {@code cms_category_audit_log}（{@code change_type=3 启用 / 4 停用}，
     * {@code audit_result=0 待审批}）。真正生效在
     * {@code CategoryAuditService#approve}。
     *
     * <p>⚠️ 阶段 3-F 之前这里有一个 {@code changeStatus(id, status, operatorId)}
     * 直接改状态，现已删除。原因见 {@link #updateCategory} 的类注释「写操作统一走审批」。
     *
     * @param id         分类 ID
     * @param changeType {@code ChangeTypeEnum} 的 3（启用）或 4（停用），其它值 400
     * @param operatorId 申请人
     */
    void submitStatusChange(Long id, Integer changeType, Long operatorId);

    /**
     * 批量更新同级排序号（拖拽后一次性提交）。
     *
     * <p>来源：B 的 {@code CategoryController#batchSort}。
     *
     * <p>⚠️ 只在<b>一个事务</b>里执行，要么整组生效要么全不生效 ——
     * 详见 {@link CategorySortItem} 的类注释。
     * <p>⚠️ 允许跨父级提交（payload 里没有 parentId），
     * 后端只按 id 改 {@code sort_no}。前端拖拽本身就限定了在同一层内，
     * 后端再加"必须同父级"的校验属于重复约束，且会让"整棵树重排"无法一次提交。
     */
    void batchUpdateSort(List<CategorySortItem> items, Long operatorId);

    /** 逻辑删除分类（有子分类或有文章时拒绝）。 */
    void deleteCategory(Long id, Long operatorId);
}
