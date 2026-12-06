package com.lab.cms.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.metadata.OrderItem;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lab.cms.base.BaseServiceImpl;
import com.lab.cms.common.context.UserContext;
import com.lab.cms.common.enums.CategoryAuditResultEnum;
import com.lab.cms.common.enums.CategoryStatusEnum;
import com.lab.cms.common.enums.ChangeTypeEnum;
import com.lab.cms.common.exception.BusinessException;
import com.lab.cms.common.exception.ErrorCode;
import com.lab.cms.common.result.PageResult;
import com.lab.cms.common.util.SqlLikeUtil;
import com.lab.cms.dto.CategoryQueryDTO;
import com.lab.cms.dto.CategorySaveDTO;
import com.lab.cms.dto.CategorySortItem;
import com.lab.cms.dto.ChangeSnapshot;
import com.lab.cms.entity.CmsArticle;
import com.lab.cms.entity.CmsCategory;
import com.lab.cms.entity.CmsCategoryAuditLog;
import com.lab.cms.mapper.CmsArticleMapper;
import com.lab.cms.mapper.CmsCategoryAuditLogMapper;
import com.lab.cms.mapper.CmsCategoryMapper;
import com.lab.cms.service.CategoryService;
import com.lab.cms.util.JsonUtils;
import com.lab.cms.vo.CategoryCountVO;
import com.lab.cms.vo.CategoryTreeVO;
import com.lab.cms.vo.CategoryVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 分类管理服务实现（B 的字段口径 + A 的工程约定）。
 *
 * <h3>写路径：<b>先审后改</b>（阶段 3-F 起，全类统一）</h3>
 * <ul>
 *   <li><b>新建 / 编辑 / 删除 / 启停用都不直接改 {@code cms_category}</b>，
 *       只写一条 {@code cms_category_audit_log}（{@code audit_result = 0 待审批}），
 *       把"改之前"和"改之后"都序列化进 {@code change_snapshot}。
 *       生效由 {@code CategoryAuditServiceImpl#approve} 按快照落地，
 *       驳回由 {@code reject} 丢弃。</li>
 *   <li><b>例外：批量排序</b>（{@link #batchUpdateSort}）。拖拽是纯 UI 动作，
 *       一次提交十几个节点，若每个都生成审批单，审批列表会被排序申请淹没。
 *       与 B 的原始实现一致。</li>
 * </ul>
 * <p>⚠️ 阶段 3-F 之前只有"新建"走审批，编辑/启停/删除直接生效，
 * 于是审批服务的 {@code UPDATE/DELETE/ENABLE/DISABLE} 四个分支成为死代码，
 * 且"启停用"同时存在"直接改"（{@code PUT /{id}/status}）与"提申请"
 * （{@code POST /status}）两条路。现已收敛为一条。
 *
 * <h3>本类"没有"做什么（同样是设计的一部分）</h3>
 * <ul>
 *   <li><b>不支持调整分类的父级</b>（即"移动分类"）。见
 *       {@code updateCategory}，给了三条理由。</li>
 *   <li><b>不级联删除</b>。见 {@code deleteCategory}。</li>
 *   <li><b>不在提交时改父级 {@code is_leaf}</b>：申请可能被驳回，
 *       提前改会把父级显示成"末级"而子分类还在。挪到了审批通过时。</li>
 * </ul>
 *
 * <h3>⚠️ 合并后最容易踩的一个坑：{@code status == 1} 的含义反了</h3>
 * <p>A 原本是 {@code 0=停用 / 1=启用}；B 改成 5 态后 {@code 1=待审批}、{@code 2=已启用}。
 * 所以本类<b>所有</b>状态判断都走 {@link CategoryStatusEnum#isEnabled(Integer)}，
 * 全类不出现裸数字 {@code 1} / {@code 2} 作为状态值。
 *
 * <h3>⚠️ 本类所有"更新"都走 {@code LambdaUpdateWrapper}，不用 {@code updateById}</h3>
 * <p>{@code updateById(entity)} 受 MP 的 {@code FieldStrategy.NOT_NULL} 影响
 * 会<b>静默跳过 null 字段</b> —— "把描述改成空"会返回成功却什么都没改。
 * 用 Wrapper 显式列出要写的列（{@code .set(...)} 对 null 也会生成
 * {@code SET x = NULL}）才能表达"清空"。
 */
@Service
public class CategoryServiceImpl extends BaseServiceImpl<CmsCategoryMapper, CmsCategory>
        implements CategoryService {

    private static final Logger log = LoggerFactory.getLogger(CategoryServiceImpl.class);

    /**
     * 分类的最大层级。
     * <p>⚠️ A 原来是 <b>2</b>（只做两级），B 的分类域按库表设计支持 <b>3</b> 级，已改为 3。
     * 改这个值会直接放开"三级分类下再挂子级"的 400 拦截。
     */
    private static final int MAX_LEVEL = 3;

    /** 顶级分类的 {@code parent_id} 约定值（不是 {@code null}，建表时的 DEFAULT 就是 0）。 */
    private static final Long ROOT_PARENT_ID = 0L;

    /** 自动生成分类编码时的时间部分格式。 */
    private static final DateTimeFormatter CODE_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    /**
     * 自动生成分类编码的最大重试次数。
     * <p>见 {@link #generateUniqueCategoryCode()}：生成后必须查重，撞了就重来，
     * 不能把"系统生成的码撞了"当成用户错误抛出去。
     */
    private static final int CODE_GENERATE_MAX_ATTEMPTS = 5;

    /**
     * 分类列表允许排序的列（<b>数据库列名</b>，不是 Java 属性名）。
     * <p>默认排序是 {@code sort_no ASC, id ASC} ——
     * {@code sort_no} 是业务人员手工调的展示顺序，它不是唯一值，
     * 所以必须再补 {@code id} 才能得到一个<b>确定的全序</b>，
     * 否则翻页时同一行可能出现在两页。
     *
     * <p>⚠️ 这里必须写 {@code sort_no} 而不是 {@code sort}：
     * 它会被直接拼进 {@code ORDER BY}，写错列名会在运行时报
     * {@code Unknown column 'sort' in 'order clause'}。
     */
    private static final String[] LIST_SORTABLE_COLUMNS = {
            "sort_no", "level", "category_name", "category_code", "create_time", "update_time", "id"
    };

    @Autowired
    private CmsArticleMapper articleMapper;

    /** 分类审批流水（所有写操作都只写这张表，审批通过才改 {@code cms_category}） */
    @Autowired
    private CmsCategoryAuditLogMapper categoryAuditLogMapper;

    // ==================== 一、查询 ====================

    @Override
    public PageResult<CategoryVO> pageCategories(CategoryQueryDTO query) {
        CategoryQueryDTO q = (query == null) ? new CategoryQueryDTO() : query;
        q.normalize();

        LambdaQueryWrapper<CmsCategory> wrapper = buildFilter(q);

        Page<CmsCategory> mpPage = q.toMpPage(LIST_SORTABLE_COLUMNS);
        if (!q.hasSortField()) {
            mpPage.addOrder(OrderItem.asc("sort_no"), OrderItem.asc("id"));
        }

        IPage<CmsCategory> page = baseMapper.selectPage(mpPage, wrapper);
        List<CmsCategory> rows = page.getRecords();
        if (rows.isEmpty()) {
            return new PageResult<>(new ArrayList<>(), page.getTotal(), page.getCurrent(), page.getSize());
        }

        // 一次 GROUP BY 拿到全部分类的文章数，再回填本页 —— 不逐行查询（那是 N+1）。
        Map<Long, Long> counts = articleCountsByCategoryId();

        List<CategoryVO> list = new ArrayList<>(rows.size());
        for (CmsCategory row : rows) {
            list.add(toVO(row, counts.get(row.getId())));
        }
        log.debug("分类列表查询 | page={} size={} total={} 本页={} 条",
                page.getCurrent(), page.getSize(), page.getTotal(), list.size());
        return new PageResult<>(list, page.getTotal(), page.getCurrent(), page.getSize());
    }

    @Override
    public List<CategoryTreeVO> listTree() {
        // 一次查全部（不假分页）：分类是"配置类"数据，量级是几十条，加 LIMIT 反而会让树缺枝。
        List<CmsCategory> all = baseMapper.selectList(Wrappers.<CmsCategory>lambdaQuery()
                .orderByAsc(CmsCategory::getSortNo)
                .orderByAsc(CmsCategory::getId));
        List<CategoryTreeVO> roots = buildTree(all);
        log.debug("分类树查询 | 分类总数={} 根节点={}", all.size(), roots.size());
        return roots;
    }

    @Override
    public List<CategoryVO> listChildren(Long parentId) {
        // ⚠️ parentId 为 null 时按 0 处理：前端"展开根层"可能不传参数。
        //    不能把 null 当成"不筛选"，那会把全部子孙都返回来，前端会把整棵树摊平渲染。
        Long pid = (parentId == null) ? ROOT_PARENT_ID : parentId;
        List<CmsCategory> rows = baseMapper.selectList(Wrappers.<CmsCategory>lambdaQuery()
                .eq(CmsCategory::getParentId, pid)
                .orderByAsc(CmsCategory::getSortNo)
                .orderByAsc(CmsCategory::getId));
        if (rows.isEmpty()) {
            return new ArrayList<>();
        }
        Map<Long, Long> counts = articleCountsByCategoryId();
        List<CategoryVO> list = new ArrayList<>(rows.size());
        for (CmsCategory row : rows) {
            list.add(toVO(row, counts.get(row.getId())));
        }
        log.debug("分类子节点查询 | parentId={} 命中={} 条", pid, list.size());
        return list;
    }

    @Override
    public List<CategoryTreeVO> subtree(Long rootId) {
        if (rootId == null) {
            return new ArrayList<>();
        }
        CmsCategory root = baseMapper.selectById(rootId);
        if (root == null) {
            // B 的原始契约：根不存在 → 空列表，不抛错。保持它。
            return new ArrayList<>();
        }

        // 全量取一次再在内存裁剪 —— 递归查库会产生 N+1（每层一次 SELECT）。
        // 分类是配置类数据，全量几十条，一次查询的代价远低于 N 次。
        List<CmsCategory> all = baseMapper.selectList(Wrappers.<CmsCategory>lambdaQuery()
                .orderByAsc(CmsCategory::getSortNo)
                .orderByAsc(CmsCategory::getId));

        Map<Long, List<CmsCategory>> byParent = new HashMap<>(Math.max(16, all.size() * 2));
        for (CmsCategory row : all) {
            byParent.computeIfAbsent(row.getParentId(), k -> new ArrayList<>()).add(row);
        }

        // 从 rootId 起做广度优先，收集整棵子树的 id。
        // ⚠️ 用 BFS 而不是 B 原来的"反复全表扫描直到不再变化"：
        //    后者在有环的脏数据上会一直循环（虽然有 MAX_LEVEL 兜着，
        //    但那个兜底是给"写路径"用的，读路径不该依赖它）。
        Set<Long> keep = new LinkedHashSet<>();
        Deque<Long> queue = new ArrayDeque<>();
        queue.add(rootId);
        while (!queue.isEmpty()) {
            Long cur = queue.poll();
            if (!keep.add(cur)) {
                continue; // 已访问（脏数据成环时靠这里跳出）
            }
            for (CmsCategory child : byParent.getOrDefault(cur, Collections.emptyList())) {
                queue.add(child.getId());
            }
        }

        List<CmsCategory> rows = new ArrayList<>(keep.size());
        for (CmsCategory row : all) {
            if (keep.contains(row.getId())) {
                rows.add(row);
            }
        }
        List<CategoryTreeVO> roots = buildTree(rows);
        log.debug("分类子树查询 | rootId={} 节点数={}", rootId, rows.size());
        return roots;
    }

    @Override
    public List<CategoryVO> search(CategoryQueryDTO query) {
        CategoryQueryDTO q = (query == null) ? new CategoryQueryDTO() : query;

        List<CmsCategory> rows = baseMapper.selectList(
                buildFilter(q).orderByAsc(CmsCategory::getLevel)
                        .orderByAsc(CmsCategory::getParentId)
                        .orderByAsc(CmsCategory::getSortNo)
                        .orderByAsc(CmsCategory::getId));
        if (rows.isEmpty()) {
            return new ArrayList<>();
        }
        Map<Long, Long> counts = articleCountsByCategoryId();
        List<CategoryVO> list = new ArrayList<>(rows.size());
        for (CmsCategory row : rows) {
            list.add(toVO(row, counts.get(row.getId())));
        }
        log.debug("分类条件查询 | 命中={} 条", list.size());
        return list;
    }

    /**
     * 把一批分类行装配成树（根节点列表）。
     *
     * <p>抽出来是因为 {@link #listTree()}（全量）与 {@link #subtree(Long)}（子树）
     * 的挂载逻辑必须<b>完全一致</b> —— 两份实现迟早会分叉，
     * 表现为"整棵树对、子树少一个节点"这种极难排查的差异。
     *
     * <p>⚠️ 父节点不在 {@code rows} 里的行会被<b>提取为根</b>，而不是丢掉。
     * 丢掉会让"库里明明有、树上却看不到"，属于最难排查的那类问题。
     * 子树场景下这正是期望行为：{@code rootId} 的父级不在集合里，它自己就是根。
     */
    private List<CategoryTreeVO> buildTree(List<CmsCategory> rows) {
        Map<Long, Long> counts = articleCountsByCategoryId();

        // 第一趟：每个分类生成一个节点（用 LinkedHashMap 保留入参顺序）
        Map<Long, CategoryTreeVO> nodes = new LinkedHashMap<>(Math.max(16, rows.size() * 2));
        for (CmsCategory row : rows) {
            CategoryTreeVO node = new CategoryTreeVO();
            fill(node, row, counts.get(row.getId()));
            nodes.put(row.getId(), node);
        }

        // 第二趟：挂到父节点下；父节点找不到的当根
        List<CategoryTreeVO> roots = new ArrayList<>();
        for (CmsCategory row : rows) {
            CategoryTreeVO node = nodes.get(row.getId());
            Long parentId = row.getParentId();
            CategoryTreeVO parent = (parentId == null || ROOT_PARENT_ID.equals(parentId))
                    ? null
                    : nodes.get(parentId);
            if (parent == null) {
                roots.add(node);
            } else {
                if (parent.getChildren() == null) {
                    parent.setChildren(new ArrayList<>());
                }
                parent.getChildren().add(node);
            }
        }
        return roots;
    }

    /**
     * 构造分类筛选条件（{@link #pageCategories} 与 {@link #search} 共用）。
     *
     * <p>⚠️ 共用是刻意的：两处各写一份，迟早出现"列表能筛出来、搜索筛不出来"，
     * 而用户只会觉得搜索坏了。
     */
    private LambdaQueryWrapper<CmsCategory> buildFilter(CategoryQueryDTO q) {
        LambdaQueryWrapper<CmsCategory> wrapper = Wrappers.lambdaQuery();
        if (StringUtils.hasText(q.getCategoryName())) {
            // ⚠️ 用 SqlLikeUtil 转义，不用 MP 的 .like()：
            //    .like() 生成 `LIKE CONCAT('%', ?, '%')`，用户传 "%" 会变成 '%%%'。
            //    {0} 是 MP 的参数占位符（最终走 PreparedStatement），不是字符串拼接。
            wrapper.apply("category_name LIKE {0}", SqlLikeUtil.containsPattern(q.getCategoryName()));
        }
        if (StringUtils.hasText(q.getCategoryCode())) {
            wrapper.eq(CmsCategory::getCategoryCode, q.getCategoryCode());
        }
        // ⚠️ 判断必须是 != null 而不是 > 0：parentId = 0 是一个有意义的筛选值（"只看顶级分类"）
        if (q.getParentId() != null) {
            wrapper.eq(CmsCategory::getParentId, q.getParentId());
        }
        if (q.getStatus() != null) {
            wrapper.eq(CmsCategory::getStatus, q.getStatus());
        }
        if (q.getIsLeaf() != null) {
            wrapper.eq(CmsCategory::getIsLeaf, q.getIsLeaf());
        }
        return wrapper;
    }

    @Override
    public CategoryVO getCategory(Long id) {
        CmsCategory category = requireCategory(id);
        return toVO(category, articleCountOf(id));
    }

    // ==================== 二、写入 ====================

    /**
     * 新建分类。
     *
     * <h3>⚠️ 四个"不由调用方决定"的字段</h3>
     * <ul>
     *   <li>{@code level}：由父级推导（父级 0 → 1；否则父级层 +1），
     *       上限 {@link #MAX_LEVEL}（3 级）。</li>
     *   <li>{@code status}：固定 {@link CategoryStatusEnum#ENABLED}（已启用）。
     *       理由：分类审批流程本步未实现，若置"待审批"则新建的分类
     *       永远无法被文章选用，功能是断的。—— 这是<b>有意的取舍</b>。</li>
     *   <li>{@code isLeaf}：新节点一定是末级（1）；若它有了父级，
     *       顺带把父级的 {@code is_leaf} 置 0。</li>
     *   <li>{@code categoryCode}：不传则自动生成（见 {@link #generateCategoryCode()}）。</li>
     * </ul>
     *
     * <h3>⚠️ 同级重名检查有一个已知的并发窗口</h3>
     * <p>用 {@code SELECT COUNT} 判断重名，然后 {@code INSERT}，严格来说是 TOCTOU。
     * 库表上 {@code idx_cat_name} 只是普通索引、不是唯一键，
     * 所以数据库不会兜底。本类选择"应用层查重 + 如实登记这个窗口"，
     * 而不是在这一步悄悄改表结构。
     *
     * @return 新分类的 id
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createCategory(CategorySaveDTO dto, Long operatorId) {
        requireOperator(operatorId);

        String name = dto.getCategoryName().trim();
        Long parentId = (dto.getParentId() == null) ? ROOT_PARENT_ID : dto.getParentId();

        int level = 1;
        CmsCategory parent = null;
        if (!ROOT_PARENT_ID.equals(parentId)) {
            parent = requireCategory(parentId);
            if (parent.getLevel() != null && parent.getLevel() >= MAX_LEVEL) {
                throw new BusinessException(ErrorCode.PARAM_ERROR,
                        "分类最多 " + MAX_LEVEL + " 级，不能给第 " + MAX_LEVEL
                                + " 级分类「" + parent.getCategoryName() + "」再挂子级");
            }
            // ⚠️ 这里原来是 `Integer.valueOf(1).equals(parent.getStatus())` ——
            //    在 5 态口径下 1 是"待审批"，会把待审批的分类当成"可挂子级"。
            if (!CategoryStatusEnum.isEnabled(parent.getStatus())) {
                throw new BusinessException(ErrorCode.CATEGORY_DISABLED,
                        "父分类「" + parent.getCategoryName() + "」当前状态为「"
                                + CategoryStatusEnum.descOf(parent.getStatus())
                                + "」，只有已启用的分类才能新建子分类");
            }
            level = (parent.getLevel() == null ? 1 : parent.getLevel()) + 1;
        }

        requireNameUnique(parentId, name, null);

        // 用户填了编码 → 校验后直接用（撞了要他自己换，这是他的输入）
        // 没填 → 系统生成，**必须自己保证不撞**（见 generateUniqueCategoryCode）
        String code;
        if (StringUtils.hasText(dto.getCategoryCode())) {
            code = dto.getCategoryCode().trim();
            requireCodeUnique(code, null);
        } else {
            code = generateUniqueCategoryCode();
        }

        CmsCategory entity = new CmsCategory();
        entity.setParentId(parentId);
        entity.setCategoryCode(code);
        entity.setCategoryName(name);
        entity.setLevel(level);
        entity.setSortNo(dto.getSortNo() == null ? 0 : dto.getSortNo());
        entity.setDescription(dto.getDescription());
        entity.setStatus(CategoryStatusEnum.PENDING.getCode());
        entity.setIsLeaf(1);

        baseMapper.insert(entity);

        // ⚠️ 插入之后才有 id，审批流水依赖这个 id，所以顺序不能反。
        //    同一事务内：要么"分类 + 待审批单"都成功，要么都不留痕。
        writeApply(entity.getId(), ChangeTypeEnum.CREATE, null, entity, operatorId);

        // 有了子分类，父级不再是末级
        // ⚠️ 注意：待审批的子分类也占一个位置，父级同样要置为非末级 ——
        //    否则审批通过后父级还显示"末级"，文章挂不上去。
        if (parent != null && !Integer.valueOf(0).equals(parent.getIsLeaf())) {
            baseMapper.update(null, Wrappers.<CmsCategory>lambdaUpdate()
                    .set(CmsCategory::getIsLeaf, 0)
                    .set(CmsCategory::getUpdateBy, operatorId)
                    .set(CmsCategory::getUpdateTime, LocalDateTime.now())
                    .eq(CmsCategory::getId, parentId));
        }

        log.info("新建分类（待审批）| id={} | code={} | name={} | parentId={} | level={} | 操作人={}",
                entity.getId(), code, name, parentId, level, operatorId);
        return entity.getId();
    }

    /**
     * 写一条待审批流水（<b>分类域所有写操作的唯一出口</b>）。
     *
     * <h3>快照的空值约定（与 {@link ChangeSnapshot} 严格一致）</h3>
     * <pre>
     *   CREATE : before = null   after = 新建的占位行（status=待审批）
     *   UPDATE : before = 原行    after = 目标值
     *   DELETE : before = 原行    after = null
     *   ENABLE : before = 原行    after = status 改成 2
     *   DISABLE: before = 原行    after = status 改成 4
     * </pre>
     *
     * <h3>⚠️ 申请人姓名从 {@link UserContext#getNickname()} 取</h3>
     * <p>方法签名里只有 {@code operatorId}，没有姓名。补姓名有两条路：
     * ① 再查一次 {@code sys_user}；② 从当前请求的 Session 里取。
     * 这里选 ② —— 登录时已经把 nickname 放进 {@code LoginUser}，
     * 再查库纯属浪费一次 IO，而且这个字段本来就是"冗余存一份当时的值"，
     * 用户后来改昵称也不该影响历史流水。
     * <p>{@code UserContext} 取不到时（比如定时任务里建分类）姓名为 null，
     * 列允许 NULL，不阻断业务。
     */
    private void writeApply(Long categoryId, ChangeTypeEnum type,
                            CmsCategory before, CmsCategory after, Long operatorId) {
        ChangeSnapshot snapshot = new ChangeSnapshot();
        snapshot.setBefore(before);
        snapshot.setAfter(after);

        LocalDateTime now = LocalDateTime.now();
        CmsCategoryAuditLog auditLog = new CmsCategoryAuditLog();
        auditLog.setCategoryId(categoryId);
        auditLog.setChangeType(type.getCode());
        auditLog.setApplicantId(operatorId);
        auditLog.setApplicantName(UserContext.getNickname());
        auditLog.setAuditResult(CategoryAuditResultEnum.PENDING.getCode());
        auditLog.setChangeSnapshot(JsonUtils.toJson(snapshot));
        auditLog.setApplyTime(now);
        auditLog.setCreateTime(now);

        categoryAuditLogMapper.insert(auditLog);
    }

    /**
     * 同一分类不允许有<b>两条</b>待审批单。
     *
     * <h3>为什么这条校验必须有</h3>
     * <p>每条待审批单里都存着"申请人提交时看到的 before 和想要的 after"。
     * 若允许并列两条：
     * <pre>
     *   t0  A 申请把「技术资讯」改名为「技术动态」   —— 快照 before=「技术资讯」
     *   t1  B 申请把「技术资讯」改名为「技术前沿」   —— 快照 before 里还是「技术资讯」
     *   t2  审批人批了第一条 → 库里变成「技术动态」
     *   t3  审批人批了第二条 → 按它的 after 落地，变成「技术前沿」
     * </pre>
     * 结果看起来"两条都生效了"，但 B 从来没看到过 A 的申请，
     * 而 B 的快照里 before 还写着「技术资讯」—— 审批记录与真实历史对不上。
     * <p>更糟的是 DELETE 与 UPDATE 并列：先批删除（分类没了），
     * 再批编辑（{@code approve} 里 {@code selectById} 为 null，直接报错），
     * 那条审批单永远挂在待办列表里，谁也处理不掉。
     *
     * <p>⚠️ B 的原始实现没有这条校验。阶段 3-F 补上，属于对 B 的加固，
     * 不改 B 的任何正常路径（单条申请时行为完全一致）。
     *
     * @param action 用于拼错误提示的动作名（"编辑"/"删除"/"启用"/"停用"）
     */
    private void requireNoPendingApply(Long categoryId, String action) {
        Long pending = categoryAuditLogMapper.selectCount(
                Wrappers.<CmsCategoryAuditLog>lambdaQuery()
                        .eq(CmsCategoryAuditLog::getCategoryId, categoryId)
                        .eq(CmsCategoryAuditLog::getAuditResult, CategoryAuditResultEnum.PENDING.getCode()));
        if (pending != null && pending > 0) {
            throw new BusinessException(ErrorCode.CONFLICT,
                    "该分类已有一条待审批的变更申请（共 " + pending
                            + " 条），请先等审批完成后再提交" + action + "申请");
        }
    }

    /** 复制业务字段（不含审计列），用于构造快照里的"影子实体"。 */
    private CmsCategory copyOf(CmsCategory src) {
        CmsCategory copy = new CmsCategory();
        copy.setId(src.getId());
        copy.setParentId(src.getParentId());
        copy.setCategoryCode(src.getCategoryCode());
        copy.setCategoryName(src.getCategoryName());
        copy.setLevel(src.getLevel());
        copy.setSortNo(src.getSortNo());
        copy.setDescription(src.getDescription());
        copy.setStatus(src.getStatus());
        copy.setIsLeaf(src.getIsLeaf());
        return copy;
    }

    /**
     * 编辑分类：改编码、名称、排序、描述。
     *
     * <h3>⚠️ 阶段 3-F 起：本方法<b>不再改 {@code cms_category}</b></h3>
     * <p>只写一条 {@code change_type = 2（编辑）}、{@code audit_result = 0（待审批）}
     * 的流水，把"改之前"和"改之后"都序列化进 {@code change_snapshot}。
     * 真正落库在 {@code CategoryAuditServiceImpl#approve} 的 {@code UPDATE} 分支。
     *
     * <p>⚠️ 所有校验（父级变更、同级重名、编码唯一）仍然在<b>提交时</b>做，
     * 不能挪到审批时：申请人提交完就该立刻知道"这个名字被占了"，
     * 等三个小时审批时才告诉他，他早就忘了自己提过什么。
     * 审批时还会<b>再校验一次重名</b>（见 {@code approve}）——
     * 因为提交到审批之间，别人可能已经建了同名分类（TOCTOU）。
     *
     * <h3>⚠️ 为什么不支持改 {@code parentId}（移动分类）</h3>
     * <ol>
     *   <li><b>要级联更新整棵子树。</b>把一级分类 A 移到另一个父级下，
     *       A 的所有子分类的 {@code level} 都要重算 —— 漏一个就出现
     *       "level=2 但它的父级也是 level=2"这种破坏树不变式的数据。</li>
     *   <li><b>要防成环。</b>把 A 挂到 A 自己的子分类下，任何递归渲染都会无限递归。</li>
     *   <li><b>收益低。</b>需要时"新建一个分类、把文章迁过去、删掉旧的"就够了。</li>
     * </ol>
     * <p>静默忽略比拒绝更糟：前端传了 {@code parentId} 却没生效，
     * 用户会以为移动成功了、刷新才发现还在原地。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateCategory(Long id, CategorySaveDTO dto, Long operatorId) {
        requireOperator(operatorId);
        CmsCategory category = requireCategory(id);

        if (dto.getParentId() != null && !dto.getParentId().equals(category.getParentId())) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "暂不支持调整分类的父级（需要级联更新整棵子树的层级），请新建分类后迁移文章");
        }

        String name = dto.getCategoryName().trim();
        requireNameUnique(category.getParentId(), name, id);

        // 编码允许改，但要继续唯一；不传则保持原值（不是清空 —— 该列 NOT NULL）
        String code = StringUtils.hasText(dto.getCategoryCode())
                ? dto.getCategoryCode().trim()
                : category.getCategoryCode();
        requireCodeUnique(code, id);

        requireNoPendingApply(id, "编辑");

        // 目标值装进一个"影子实体"当快照的 after —— 库里的行一个字节都不动。
        // ⚠️ status 保持原值：编辑名称不应该顺手把"已停用"改成"已启用"。
        CmsCategory after = new CmsCategory();
        after.setId(category.getId());
        after.setParentId(category.getParentId());
        after.setCategoryCode(code);
        after.setCategoryName(name);
        after.setLevel(category.getLevel());
        after.setSortNo(dto.getSortNo() == null ? 0 : dto.getSortNo());
        after.setDescription(dto.getDescription());
        after.setStatus(category.getStatus());
        after.setIsLeaf(category.getIsLeaf());

        writeApply(category.getId(), ChangeTypeEnum.UPDATE, category, after, operatorId);
        log.info("提交分类编辑申请（待审批）| id={} | code={} | name={} | 操作人={}",
                id, code, name, operatorId);
    }

    /**
     * 提交启用 / 停用<b>申请</b>（走审批）。
     *
     * <p>来源：B 的 {@code CategoryService#submitStatusChange}，
     * 阶段 3-F 并入。
     *
     * <h3>⚠️ 这取代了原来的 {@code changeStatus(id, status, operatorId)}</h3>
     * <p>原方法<b>直接</b>把 {@code status} 改成 2 或 4，只挡住"待审批 → 直接启用"
     * 这一个洞。阶段 3-F 把它整个删掉，理由是：同一个"启停用"动作存在
     * "直接改（{@code PUT /{id}/status}）"和"提申请（{@code POST /status}）"两条路，
     * 前端不知道该调哪个，审计上也分不清"谁批的"。
     * 现在只有一条路：<b>提申请 → 有 {@code category:audit} 权限的人批</b>。
     *
     * <h3>三道校验，顺序按"用户最容易犯的错"排</h3>
     * <ol>
     *   <li><b>类型合法</b>：只接受 3（启用）/ 4（停用）。1/2/5 是新增/编辑/删除，
     *       走这个接口等于"用启停用接口干编辑的活"。</li>
     *   <li><b>不是重复申请</b>：已经是目标状态就别提。这一条是 B 没有的 ——
     *       没有它会积累大量"启用一个已启用的分类"的空申请，审批人白点。</li>
     *   <li><b>停用前没有子分类</b>：否则父级已停用、子级仍是启用态，
     *       而文章选用分类走的是子级 —— 停用父级完全没有效果，属于
     *       "看起来生效了其实没有"。这一条也是 B 没有的（B 只在删除时查子级）。</li>
     * </ol>
     *
     * <p>⚠️ 申请提交后分类<b>状态不变</b>（还是原状态），只是多了一条待审批单。
     * 它既不会变成"待审批待生效"的中间态 —— {@code status=1} 只属于"新建占位"，
     * 启停申请不改状态位。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void submitStatusChange(Long id, Integer changeType, Long operatorId) {
        requireOperator(operatorId);
        CmsCategory category = requireCategory(id);

        ChangeTypeEnum type = ChangeTypeEnum.getByCode(changeType);
        if (type != ChangeTypeEnum.ENABLE && type != ChangeTypeEnum.DISABLE) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "启停申请只接受 3（启用）或 4（停用），当前传入：" + changeType);
        }

        Integer target = (type == ChangeTypeEnum.ENABLE)
                ? CategoryStatusEnum.ENABLED.getCode()
                : CategoryStatusEnum.DISABLED.getCode();
        if (target.equals(category.getStatus())) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "分类「" + category.getCategoryName() + "」当前已是「"
                            + CategoryStatusEnum.descOf(target) + "」，无需重复申请");
        }

        if (type == ChangeTypeEnum.DISABLE) {
            long children = baseMapper.selectCount(Wrappers.<CmsCategory>lambdaQuery()
                    .eq(CmsCategory::getParentId, id));
            if (children > 0) {
                throw new BusinessException(ErrorCode.CATEGORY_HAS_CHILDREN,
                        "该分类下还有 " + children + " 个子分类，请先停用子分类");
            }
        }

        requireNoPendingApply(id, type == ChangeTypeEnum.ENABLE ? "启用" : "停用");

        CmsCategory after = copyOf(category);
        after.setStatus(target);

        writeApply(id, type, category, after, operatorId);
        log.info("提交分类启停申请（待审批）| id={} | name={} | {} → {} | 操作人={}",
                id, category.getCategoryName(), CategoryStatusEnum.descOf(category.getStatus()),
                CategoryStatusEnum.descOf(target), operatorId);
    }

    /**
     * 批量更新排序号。
     *
     * <h3>为什么在 Java 里循环而不是一条 {@code CASE WHEN} 批量 SQL</h3>
     * <p>一条 SQL 写法是
     * {@code UPDATE cms_category SET sort_no = CASE id WHEN 1 THEN 10 WHEN 2 THEN 20 END WHERE id IN (...)}，
     * 性能更好但可读性差很多、且拼 SQL 容易出错。
     * 排序操作是低频动作（一次拖拽 = 十几行），循环足够；
     * 真正的性能问题在"每条一个事务"，而这里已经在同一个事务里。
     *
     * <h3>⚠️ 逐条校验影响行数，不能静默跳过</h3>
     * <p>{@code updateById} 对不存在的 id 返回 0 而不抛异常。若全部静默，
     * 前端会以为"排序保存成功"，刷新后顺序没变 —— 用户会反复拖。
     * 这里只要有一行没更新到，就整体回滚并报出是哪个 id。
     *
     * <h3>⚠️ 为什么不用 {@code updateById(entity)} 而是手写 Wrapper</h3>
     * <p>{@code updateById} 会把实体里所有非 null 字段都写一遍，
     * 这里只想改 {@code sort_no}。虽然本方法构造的实体确实只有两个字段非 null，
     * 但显式 Wrapper 能把"这次只改一列"写在代码里，读的人不用去推
     * "MP 会不会把别的字段覆盖成 null"。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void batchUpdateSort(List<CategorySortItem> items, Long operatorId) {
        requireOperator(operatorId);
        if (items == null || items.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "排序列表不能为空");
        }

        LocalDateTime now = LocalDateTime.now();
        for (CategorySortItem item : items) {
            int rows = baseMapper.update(null, Wrappers.<CmsCategory>lambdaUpdate()
                    .set(CmsCategory::getSortNo, item.getSortNo())
                    .set(CmsCategory::getUpdateBy, operatorId)
                    .set(CmsCategory::getUpdateTime, now)
                    .eq(CmsCategory::getId, item.getId()));
            if (rows == 0) {
                throw new BusinessException(ErrorCode.CATEGORY_NOT_FOUND,
                        "分类不存在或已被删除，id=" + item.getId());
            }
        }
        log.info("分类批量排序 | 条数={} | 操作人={}", items.size(), operatorId);
    }

    /**
     * 提交删除分类<b>申请</b>（走审批，逻辑删除发生在审批通过时）。
     *
     * <h3>两道保护，顺序有意为之</h3>
     * <ol>
     *   <li><b>先查子分类</b> → 12002。先查它是因为"删父级"的错更明显、
     *       提示更具体。</li>
     *   <li><b>再查文章引用</b> → 12003。文章引用是"逻辑外键"
     *       （{@code cms_article.category_id} 上没有真实外键约束），
     *       数据库不会拦，只能应用层拦。</li>
     * </ol>
     * <p>这两道校验必须留在<b>提交时</b>：删除是不可逆操作（逻辑删除也占着唯一键），
     * 让申请人等审批完才被告知"这分类下面还有 20 篇文章"，体验比拒绝更差。
     * <p>⚠️ 审批时<b>不重跑</b>这两道校验：提交到审批之间若有人往该分类下加了文章，
     * 说明审批人应该在批之前自己看一眼。重跑会让"提交时通过、审批时拒绝"成为常态，
     * 而驳回理由只能写一句"分类下已有文章"，申请人会以为是系统出错了。
     *
     * <h3>⚠️ 为什么不级联删除子分类与文章</h3>
     * <p>级联删除让"删一个分类"变成"可能删掉一批文章"的不可预期操作。
     * 所以本接口<b>只拒绝、不代劳</b>。
     *
     * <h3>⚠️ 父级 {@code is_leaf} 的恢复挪到了审批通过时</h3>
     * <p>阶段 3-F 之前这里是"删完顺手把父级置回末级"。现在删除本身不发生，
     * 提交时不能动父级 —— 否则申请被驳回后，父级已经显示成"末级"，
     * 而它的子分类还好端端在树里。
     * <p>恢复逻辑现在在 {@code CategoryAuditServiceImpl#approve} 的 {@code DELETE} 分支，
     * 并且那里已经改用显式 Wrapper 补 {@code update_by / update_time}。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteCategory(Long id, Long operatorId) {
        requireOperator(operatorId);
        CmsCategory category = requireCategory(id);

        long children = baseMapper.selectCount(Wrappers.<CmsCategory>lambdaQuery()
                .eq(CmsCategory::getParentId, id));
        if (children > 0) {
            throw new BusinessException(ErrorCode.CATEGORY_HAS_CHILDREN,
                    "该分类下还有 " + children + " 个子分类，请先删除或调整子分类");
        }

        long articles = articleMapper.selectCount(Wrappers.<CmsArticle>lambdaQuery()
                .eq(CmsArticle::getCategoryId, id));
        if (articles > 0) {
            throw new BusinessException(ErrorCode.CATEGORY_HAS_ARTICLES,
                    "该分类下还有 " + articles + " 篇文章，请先转移或删除这些文章");
        }

        requireNoPendingApply(id, "删除");

        writeApply(id, ChangeTypeEnum.DELETE, category, null, operatorId);
        log.info("提交分类删除申请（待审批）| id={} | name={} | 操作人={}",
                id, category.getCategoryName(), operatorId);
    }

    // ==================== 三、私有工具 ====================

    /**
     * 自动生成分类编码：{@code CAT_ + yyyyMMddHHmmss + 6 位随机数}。
     *
     * <p>为什么不按名称生成拼音：中文转拼音要引第三方库、多音字会撞车，
     * 而编码的作用是"稳定唯一标识"，可读性只是加分项。
     * 时间戳保证有序、随机后缀避免同秒并发重复。
     *
     * <p>⚠️ 库表 {@code idx_cat_code} 是<b>普通索引不是唯一键</b>，
     * 所以唯一性只由应用层保证 —— 生成方必须自己查重（见 {@link #generateUniqueCategoryCode()}）。
     */
    private String generateCategoryCode() {
        return "CAT_" + LocalDateTime.now().format(CODE_TIME_FORMAT)
                + String.format("%06d", ThreadLocalRandom.current().nextInt(1000000));
    }

    /**
     * 生成一个<b>当前确实未被占用</b>的分类编码。
     *
     * <h3>⚠️ 这里为什么必须循环重试</h3>
     * <p>原实现是"生成一个 → {@code requireCodeUnique} 查重 → 撞了抛
     * {@code PARAM_ERROR}「分类编码已被占用，请换一个」"。
     * 这是个真 bug，而且失败方式很具体：
     * <ul>
     *   <li>编码是<b>系统自己生成</b>的，用户从头到尾没填过 ——
     *       报错让"请换一个"，用户根本无从换，界面上也没有这个输入框。</li>
     *   <li>原随机后缀只有 <b>3 位</b>（1000 种/秒）。同一秒内连续建两个分类，
     *       碰撞概率就是 1/1000。测试里连着建父子分类，跑多了必然偶发失败
     *       （实测在 2026-11-29 的一次打包中复现：{@code testDeleteRejectsWhenHasChildren}
     *       因"分类编码「CAT_20261129162348619」已被占用"报错）。</li>
     * </ul>
     * <p>正确做法是：<b>谁生成的，谁负责撞了重来</b>。
     * 随机位同时提到 6 位（100 万种/秒），两次都撞的概率已可忽略，
     * 循环 5 次仍撞才判定为异常（此时不是随机问题，是别的地方出了问题）。
     *
     * <p>⚠️ 为什么"重试"不是"打补丁"：自动生成唯一标识本来就必须处理碰撞，
     * 这是生成器的职责。把它推给调用方（抛给用户）才是错的。
     *
     * <p>⚠️ <b>本方法挡不住并发</b>：两个请求可能同时查到"没有"，然后各自插入
     * 同一个 code。根因是 {@code idx_cat_code} 是普通索引而非唯一键
     * （不加唯一键是为了让逻辑删除的 code 可以复用，见建库总纲）。
     * 课程项目无并发建分类场景，**代价如实登记**；要彻底解决得改成
     * "唯一键 + 编码带随机后缀不复用"，会牺牲 code 的可读性。
     *
     * @throws BusinessException 连续 {@link #CODE_GENERATE_MAX_ATTEMPTS} 次都撞
     */
    private String generateUniqueCategoryCode() {
        for (int attempt = 1; attempt <= CODE_GENERATE_MAX_ATTEMPTS; attempt++) {
            String candidate = generateCategoryCode();
            if (!codeExists(candidate)) {
                return candidate;
            }
            log.warn("自动生成的分类编码已被占用，重新生成 | code={} | 第 {} 次",
                    candidate, attempt);
        }
        throw new BusinessException(ErrorCode.PARAM_ERROR,
                "分类编码自动生成连续 " + CODE_GENERATE_MAX_ATTEMPTS
                        + " 次发生碰撞，请稍后重试或手工指定编码");
    }

    /** 编码是否已被占用（口径与 {@link #requireCodeUnique} 一致：只看未逻辑删除的行）。 */
    private boolean codeExists(String code) {
        return baseMapper.selectCount(Wrappers.<CmsCategory>lambdaQuery()
                .eq(CmsCategory::getCategoryCode, code)) > 0;
    }

    /**
     * 按 id 查分类，不存在直接抛 {@code CATEGORY_NOT_FOUND(12001)}。
     * <p>⚠️ MP 的 {@code selectById} 自带 {@code deleted = 0}，
     * 所以"id 不存在"与"id 存在但已逻辑删除"合并成同一个结果 —— 这是刻意的。
     */
    private CmsCategory requireCategory(Long id) {
        if (id == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "分类 ID 不能为空");
        }
        CmsCategory category = baseMapper.selectById(id);
        if (category == null) {
            throw new BusinessException(ErrorCode.CATEGORY_NOT_FOUND);
        }
        return category;
    }

    /**
     * 校验操作人存在（即"已登录"）。
     * <p>Service 可能被非 HTTP 入口调用（定时任务、别的 Service），
     * 那时 {@code operatorId} 会是 null，不在这里拦住就会写出
     * {@code create_by = null} 的脏行。
     */
    private void requireOperator(Long operatorId) {
        if (operatorId == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "请先登录");
        }
    }

    /**
     * 同级重名检查。
     *
     * @param excludeId 编辑场景要排除自己，否则"不改名只改排序"会被自己判为重复
     */
    private void requireNameUnique(Long parentId, String name, Long excludeId) {
        LambdaQueryWrapper<CmsCategory> wrapper = Wrappers.<CmsCategory>lambdaQuery()
                .eq(CmsCategory::getParentId, parentId)
                .eq(CmsCategory::getCategoryName, name);
        if (excludeId != null) {
            wrapper.ne(CmsCategory::getId, excludeId);
        }
        if (baseMapper.selectCount(wrapper) > 0) {
            throw new BusinessException(ErrorCode.CATEGORY_NAME_DUPLICATE,
                    "同级下已存在同名分类「" + name + "」");
        }
    }

    /**
     * 分类编码全局唯一检查（编码是跨系统对接标识，不按父级分区）。
     *
     * @param excludeId 编辑场景排除自己
     */
    private void requireCodeUnique(String code, Long excludeId) {
        LambdaQueryWrapper<CmsCategory> wrapper = Wrappers.<CmsCategory>lambdaQuery()
                .eq(CmsCategory::getCategoryCode, code);
        if (excludeId != null) {
            wrapper.ne(CmsCategory::getId, excludeId);
        }
        if (baseMapper.selectCount(wrapper) > 0) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "分类编码「" + code + "」已被占用，请换一个");
        }
    }

    /** 单个分类的文章数（详情接口用；列表用批量版，避免 N+1）。 */
    private Long articleCountOf(Long categoryId) {
        return articleMapper.selectCount(Wrappers.<CmsArticle>lambdaQuery()
                .eq(CmsArticle::getCategoryId, categoryId));
    }

    /**
     * 全部分类的文章数（一次 {@code GROUP BY}，返回 categoryId → 文章数）。
     *
     * <p>⚠️ 刻意"查全部再筛本页"而不是"按本页 id 拼 {@code IN}"：
     * 后者的 {@code selectBatchIds(空集合)} 会拼出 {@code IN ()} ——
     * 那是 MySQL <b>语法错误</b>（不是"返回空"）。
     *
     * <p>⚠️ 返回的 Map 可能<b>不含</b>本页某些分类（那些分类下没有文章），
     * 调用方拿到 null，VO 里显示为 null 而不是 0。前端用 {@code ?? 0} 兜底即可。
     */
    private Map<Long, Long> articleCountsByCategoryId() {
        List<CategoryCountVO> rows = articleMapper.countAllGroupByCategoryId();
        Map<Long, Long> map = new HashMap<>(Math.max(8, rows.size() * 2));
        for (CategoryCountVO row : rows) {
            map.put(row.getCategoryId(), row.getCnt());
        }
        return map;
    }

    /** Entity → VO（含中文状态与文章数）。 */
    private CategoryVO toVO(CmsCategory src, Long articleCount) {
        CategoryVO vo = new CategoryVO();
        fill(vo, src, articleCount);
        return vo;
    }

    /**
     * 把实体字段搬到 VO 上。
     *
     * <p>参数收的是父类型 {@link CategoryVO}，所以列表 VO 与树 VO
     * （{@code CategoryTreeVO extends CategoryVO}）共用同一份映射 ——
     * 不会出现"列表改了字段树没跟上"。
     */
    private void fill(CategoryVO target, CmsCategory src, Long articleCount) {
        target.setId(src.getId());
        target.setParentId(src.getParentId());
        target.setCategoryCode(src.getCategoryCode());
        target.setCategoryName(src.getCategoryName());
        target.setLevel(src.getLevel());
        target.setSortNo(src.getSortNo());
        target.setDescription(src.getDescription());
        target.setStatus(src.getStatus());
        // 中文与颜色都来自枚举 —— 前端不再维护第二份映射表
        target.setStatusDesc(CategoryStatusEnum.descOf(src.getStatus()));
        target.setStatusColor(CategoryStatusEnum.colorOf(src.getStatus()));
        target.setIsLeaf(src.getIsLeaf());
        target.setArticleCount(articleCount);
        target.setCreateTime(src.getCreateTime());
        target.setUpdateTime(src.getUpdateTime());
    }
}
