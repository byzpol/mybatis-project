package com.lab.cms.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.lab.cms.common.exception.BusinessException;
import com.lab.cms.common.exception.ErrorCode;
import com.lab.cms.config.SpringConfig;
import com.lab.cms.dto.CategoryQueryDTO;
import com.lab.cms.dto.CategorySaveDTO;
import com.lab.cms.entity.CmsArticle;
import com.lab.cms.entity.CmsCategory;
import com.lab.cms.mapper.CmsArticleMapper;
import com.lab.cms.mapper.CmsCategoryMapper;
import com.lab.cms.vo.CategoryTreeVO;
import com.lab.cms.vo.CategoryVO;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.util.List;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 【S24】分类管理接口的业务规则测试（真库，事务内回滚）。
 *
 * <h3>为什么用 {@code @Transactional} 而不是"造完自己清理"</h3>
 * <p>本类的每个用例都在事务里跑，方法结束时自动回滚 ——
 * 不需要写 {@code @After} 物理删除，也不会给基线数据留下残留。
 * <p>⚠️ 这条能成立的前提是"被测代码不自己开新事务"：
 * {@code CategoryServiceImpl} 上的 {@code @Transactional} 是默认传播（REQUIRED），
 * 会<b>加入</b>测试的事务而不是新建一个 —— 所以回滚有效。
 * 若哪天有人把某个方法改成 {@code REQUIRES_NEW}，本类的清理保证就失效了
 * （这是 {@code AbstractArticleApiTest} 类注释里同样提醒过的一条边界）。
 *
 * <h3>本类专门钉住的两个"静默失效"陷阱</h3>
 * <ol>
 *   <li><b>{@code updateById} 跳过 null 字段</b> → "把描述清空"会返回成功却没改。
 *       用例 {@link #testUpdateClearsDescriptionAndSortToNullishValues()} 直接查库断言。</li>
 *   <li><b>逻辑删除不填审计列</b> → "删了但看不出谁删的"。
 *       用例 {@link #testDeleteWritesAuditColumns()} 断言 {@code update_by}。</li>
 * </ol>
 * <p>两条都是"接口返回 200、日志无异常、只有库里不对"的典型，
 * 靠肉眼 review 很难发现，必须用断言钉住。
 */
@RunWith(SpringJUnit4ClassRunner.class)
@ContextConfiguration(classes = SpringConfig.class)
@Transactional
public class CategoryServiceRuleTest {

    /** 编辑账号：种子数据里它有 category:manage。 */
    private static final Long EDITOR_ID = 2L;

    /** 审批人：种子数据里只有 admin(4) 有 {@code category:audit} 权限 */
    private static final Long ADMIN_ID = 4L;

    /** 演示用的顶级分类（"技术资讯"，种子里 level=1）。 */
    private static final Long TOP_CATEGORY_ID = 1L;

    /**
     * 种子数据里"挂了文章"的叶子分类（id=12「后端开发」，实测 7 篇）。
     *
     * <p>⚠️ 实测发现：<b>种子文章全部挂在二级分类上，顶级分类（1/2/3）下没有任何文章</b>。
     * 这是一条业务事实（文章挂叶子、顶级只做聚合），不是代码强制的约束 ——
     * 因此本类不再假设"顶级分类下有文章"，需要文章的场景一律用本常量。
     * <p>断言只写 {@code > 0} 而不写具体条数：Task #72 真机联调会往库里新增文章，
     * 硬编码 7 会在那之后变成假失败。
     */
    private static final Long LEAF_CATEGORY_WITH_ARTICLES = 12L;

    /** 一定不存在的 id。 */
    private static final Long NOT_EXIST_ID = 99999999L;

    @Autowired
    private CategoryService categoryService;

    @Autowired
    private CmsCategoryMapper categoryMapper;

    @Autowired
    private CmsArticleMapper articleMapper;

    /** 审批服务：用例里"新建后批准"要用（见 {@link #createApproved}） */
    @Autowired
    private CategoryAuditService categoryAuditService;

    @Autowired
    private DataSource dataSource;

    private JdbcTemplate jdbc;

    private JdbcTemplate jdbc() {
        if (jdbc == null) {
            jdbc = new JdbcTemplate(dataSource);
        }
        return jdbc;
    }

    private String uniqueName(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    private CategorySaveDTO dto(String name, Long parentId) {
        CategorySaveDTO dto = new CategorySaveDTO();
        dto.setCategoryName(name);
        dto.setParentId(parentId);
        dto.setSortNo(5);
        return dto;
    }

    // ==================== 审批流测试辅助 ====================

    /**
     * 建分类 → 立刻审批通过。
     *
     * <h3>⚠️ 为什么本类的用例不能只调 {@code createCategory}</h3>
     * <p>阶段 3 并入 B 之后，<b>新建分类是"待审批(1)"而不是"已启用(2)"</b>
     * （见 {@code CategoryServiceImpl} 的类注释与总纲验收第 6 条）。
     * 而 {@code createCategory} 有一条规则："父分类必须已启用才能挂子级"。
     * 于是所有"先建父、再建子"的用例，父级建完还停在 1，第二步直接被拒。
     *
     * <p>这不是测试写错了，是<b>业务前提变了</b>：真实用户建完一级分类，
     * 也要等管理员批过之后才能往里挂子级。把"建 + 批"封成一个 helper，
     * 用例读起来仍然是一句话，而且顺便把审批链路也覆盖了
     * （{@code approve} 里"待审批 → 已启用"的流转、流水回填都会真实执行）。
     *
     * @param name     分类名
     * @param parentId 父级 ID，顶级传 0
     * @return 新分类 ID（此时 status = 2 已启用）
     */
    private Long createApproved(String name, Long parentId) {
        Long id = categoryService.createCategory(dto(name, parentId), EDITOR_ID);
        approveCategory(id);
        return id;
    }

    /**
     * 把某个分类最近一条待审批流水批掉。
     *
     * <p>用 JDBC 直接取 {@code logId} 而不是走分页接口：
     * 本类是 Service 层的规则测试，不启动 MVC，没必要为了拿一个 id 去翻页。
     */
    private void approveCategory(Long categoryId) {
        Long logId = jdbc().queryForObject(
                "SELECT id FROM cms_category_audit_log "
                        + "WHERE category_id = ? AND audit_result = 0 ORDER BY id DESC LIMIT 1",
                Long.class, categoryId);
        assertNotNull("新建分类应产生一条待审批流水（change_type=1, audit_result=0）", logId);
        categoryAuditService.approve(logId, "单测审批通过", ADMIN_ID);
    }

    /**
     * 断言某分类当前<b>没有</b>待审批单。
     *
     * <p>用在"提交被拒"的用例后面：拒绝必须发生在写流水<b>之前</b>，
     * 否则用户看到一个 400 提示、审批人却在待办里看到一条申请，
     * 而申请人以为自己没提交成功。
     */
    private void assertNoPendingApply(Long categoryId) {
        Long pending = jdbc().queryForObject(
                "SELECT COUNT(*) FROM cms_category_audit_log WHERE category_id = ? AND audit_result = 0",
                Long.class, categoryId);
        assertEquals("提交被拒后不应留下待审批流水", Long.valueOf(0L), pending);
    }

    /** 某分类的待审批单数量。 */
    private long pendingCount(Long categoryId) {
        Long n = jdbc().queryForObject(
                "SELECT COUNT(*) FROM cms_category_audit_log WHERE category_id = ? AND audit_result = 0",
                Long.class, categoryId);
        return n == null ? 0L : n;
    }

    // ==================== 一、新建与层级 ====================

    @Test
    public void testCreateComputesLevelAndAppearsInTree() {
        String top = uniqueName("S24顶级");
        String child = uniqueName("S24子级");

        // ⚠️ 顶级要"建 + 批"（createApproved）：不批就还是待审批，
        //    下一步给它挂子级会因"父分类未启用"被拒 —— 这是审批流生效后的正常前提。
        Long topId = createApproved(top, 0L);
        assertNotNull(topId);
        Long childId = categoryService.createCategory(dto(child, topId), EDITOR_ID);

        // level 由 parentId 推导，不由入参决定
        // ⚠️ 两侧都用 Integer.valueOf：若写成 `1, levelOf(...)`（基本类型字面量 + 包装类型）
        //    会同时匹配 assertEquals(String,long,long) 与 assertEquals(String,Object,Object) → 编译期歧义
        assertEquals("顶级分类 level 应为 1", Integer.valueOf(1), levelOf(topId));
        assertEquals("二级分类 level 应为 2", Integer.valueOf(2), levelOf(childId));

        // 挂在正确的父节点下
        List<CategoryTreeVO> tree = categoryService.listTree();
        CategoryTreeVO topNode = findNode(tree, topId);
        assertNotNull("新建的顶级分类应出现在树根上", topNode);
        assertNotNull("顶级分类应带上 children", topNode.getChildren());
        assertEquals("顶级分类下应有 1 个子节点", 1, topNode.getChildren().size());
        assertEquals(childId, topNode.getChildren().get(0).getId());

        // 叶子节点没有 children（Jackson 会因此不输出该字段）
        assertNull("叶子节点的 children 应为 null（而不是空数组）",
                topNode.getChildren().get(0).getChildren());

        System.out.println("[S24] 分类树：顶级 id=" + topId + "（level=" + levelOf(topId)
                + "），子级 id=" + childId + "（level=" + levelOf(childId) + "）");
    }

    /**
     * 回归用例（2026-11-29 一次真实打包中复现过）：
     * <b>自动生成的分类编码必须由生成方自己保证不撞。</b>
     *
     * <h3>⚠️ 这个用例解决的是一个"用户无法处理的错误"</h3>
     * <p>原实现是「生成 → {@code requireCodeUnique} 查重 → 撞了抛
     * {@code PARAM_ERROR}「分类编码已被占用，请换一个」」。
     * 但编码是<b>系统自己生成</b>的 —— 用户没填过，界面上也没有这个输入框。
     * 报错让他"换一个"，他无从换。
     *
     * <h3>⚠️ 为什么这样写能稳定复现，而不是靠运气</h3>
     * <p>原随机后缀只有 <b>3 位</b>（1000 种/秒），碰撞概率 1/1000。
     * 本用例连续建 30 个分类，<b>必然全部落在同一秒内</b>（建 30 个远快于 1 秒）。
     * 若实现没做"撞了重来"，这里会稳定失败；做了就能过。
     * 用 30 而不是 2，是为了把"偶发"变成"确定"，否则修没修好都看不出来。
     *
     * <p>顺带断言编码<b>两两不同</b>：如果重试写成"撞了就返回同一个"，
     * 数量对了、但库里全是重复编码 —— 索引是普通索引，数据库不会拦。
     */
    @Test
    public void testGeneratedCategoryCodesNeverCollide() {
        java.util.Set<String> codes = new java.util.HashSet<>();
        for (int i = 0; i < 30; i++) {
            Long id = categoryService.createCategory(dto(uniqueName("S24编码"), 0L), EDITOR_ID);
            String code = categoryMapper.selectById(id).getCategoryCode();
            assertNotNull("自动生成的编码不应为空", code);
            assertTrue("自动生成的编码必须两两不同，重复值=" + code, codes.add(code));
        }
        System.out.println("[S24] 连续创建 30 个分类：自动编码无重复（生成-查重-重试 生效）");
    }

    /**
     * ⚠️ 本用例在合并时被<b>改写了判定方向</b>，这是一处容易漏掉的连带影响。
     *
     * <p>A 原来只支持两级，所以原文断言"给二级分类再挂子级 → 400"。
     * B 的分类域按库表 {@code level} 的设计支持 <b>3 级</b>，合并后上限改成 3，
     * 于是"三级"从<b>被拒</b>变成<b>合法</b>，真正该拒的是<b>第四级</b>。
     *
     * <p>如果只改 {@code MAX_LEVEL} 而不改这条测试，测试会红；
     * 如果不改 {@code MAX_LEVEL} 也不改测试，那么 B 的三级分类功能在合并后是断的
     * —— 而这不会在任何编译或启动检查里暴露。
     */
    @Test
    public void testCreateRejectsFourthLevel() {
        // ⚠️ 三级都要"建 + 批"：每一级都要当下一级的父级，必须先是已启用状态
        Long lv1 = createApproved(uniqueName("S24一级"), 0L);
        Long lv2 = createApproved(uniqueName("S24二级"), lv1);
        // 三级现在是合法的
        Long lv3 = createApproved(uniqueName("S24三级"), lv2);
        assertEquals("三级分类 level 应为 3", Integer.valueOf(3), levelOf(lv3));

        try {
            categoryService.createCategory(dto(uniqueName("S24四级"), lv3), EDITOR_ID);
            fail("给三级分类再挂子级应当被拒（本项目最多三级）");
        } catch (BusinessException e) {
            assertEquals("应返回 400 参数错误", ErrorCode.PARAM_ERROR.getCode(), e.getCode());
            System.out.println("[S24] 四级分类被拒：" + e.getMessage());
        }
    }

    @Test
    public void testCreateRejectsDuplicateNameAmongSiblings() {
        String name = uniqueName("S24重名");
        categoryService.createCategory(dto(name, 0L), EDITOR_ID);

        try {
            categoryService.createCategory(dto(name, 0L), EDITOR_ID);
            fail("同级重名应当被拒");
        } catch (BusinessException e) {
            assertEquals(ErrorCode.CATEGORY_NAME_DUPLICATE.getCode(), e.getCode());
            System.out.println("[S24] 同级重名被拒：" + e.getMessage());
        }

        // ⚠️ 关键补充：**不同父级下同名是允许的**（cms_category 上没有唯一键，
        //    只有 idx_category_name 普通索引）。这条断言把"同级"这个限定钉住。
        //    另一个父级要能挂子级，所以走"建 + 批"。
        Long anotherParent = createApproved(uniqueName("S24另一父"), 0L);
        Long sameNameElsewhere = categoryService.createCategory(dto(name, anotherParent), EDITOR_ID);
        assertNotNull("不同父级下允许同名分类", sameNameElsewhere);
        System.out.println("[S24] 不同父级下同名分类创建成功，id=" + sameNameElsewhere);
    }

    @Test
    public void testCreateRejectsDisabledParent() {
        // 要让它能"停用"，先得是已启用 → 走"建 + 批"
        Long parentId = createApproved(uniqueName("S24待停用父"), 0L);
        // ⚠️ 阶段 3-F 起启停用也走审批：提交(4=停用) → 批 → 库里才是 4
        categoryService.submitStatusChange(parentId, 4, EDITOR_ID);
        approveCategory(parentId);
        assertEquals("审批通过后父级应为已停用(4)", Integer.valueOf(4), statusOf(parentId));

        try {
            categoryService.createCategory(dto(uniqueName("S24停用父下的子"), parentId), EDITOR_ID);
            fail("父分类停用时不应允许新建子分类");
        } catch (BusinessException e) {
            assertEquals(ErrorCode.CATEGORY_DISABLED.getCode(), e.getCode());
            System.out.println("[S24] 停用父级下建子级被拒：" + e.getMessage());
        }
    }

    @Test
    public void testCreateRejectsUnknownParent() {
        try {
            categoryService.createCategory(dto(uniqueName("S24孤儿"), NOT_EXIST_ID), EDITOR_ID);
            fail("父分类不存在时应当被拒");
        } catch (BusinessException e) {
            assertEquals(ErrorCode.CATEGORY_NOT_FOUND.getCode(), e.getCode());
        }
    }

    @Test
    public void testCreateWithoutOperatorIsRejected() {
        try {
            categoryService.createCategory(dto(uniqueName("S24无操作人"), 0L), null);
            fail("operatorId 为 null 时应被拒（Service 可能被非 HTTP 入口调用）");
        } catch (BusinessException e) {
            assertEquals(ErrorCode.UNAUTHORIZED.getCode(), e.getCode());
        }
    }

    // ==================== 二、编辑（钉住 updateById 跳过 null 的陷阱） ====================

    /**
     * ⚠️ 本用例是"静默失效"陷阱的判据，阶段 3-F 起判据搬到了 {@code approve} 里。
     *
     * <p>阶段 3-F 之前 {@code updateCategory} 直接落库，判的是"服务实现有没有用
     * {@code updateById}"。现在提交申请不落库，落库发生在
     * {@code CategoryAuditServiceImpl#approve} 的 {@code UPDATE} 分支 ——
     * <b>同一个陷阱只是换了位置</b>：B 原来那里就是 {@code updateById(after)}，
     * 于是"申请的变更里包含『把描述清空』" 审批通过后描述还在，
     * 而审批状态显示"已通过"。本用例同时钉住两件事：
     * <ol>
     *   <li>提交后库<b>不</b>变（先审后改的语义）；</li>
     *   <li>审批后 null 真的写进去了（不是被 NOT_NULL 跳过）。</li>
     * </ol>
     */
    @Test
    public void testUpdateClearsDescriptionAndSortToNullishValues() {
        String name = uniqueName("S24清空描述");
        CategorySaveDTO create = dto(name, 0L);
        create.setDescription("这一段稍后要被清空");
        Long id = categoryService.createCategory(create, EDITOR_ID);
        // ⚠️ 必须先批掉 CREATE 单：否则该分类已有一条待审批单，
        //    updateCategory 会被 requireNoPendingApply 直接拦成 409。
        approveCategory(id);
        assertEquals("这一段稍后要被清空", descriptionOf(id));

        // 第二次把 description 传 null（"清空"）、sortNo 传 null（"归 0"）
        CategorySaveDTO update = new CategorySaveDTO();
        update.setCategoryName(name);
        update.setParentId(0L);
        update.setSortNo(null);
        update.setDescription(null);
        categoryService.updateCategory(id, update, EDITOR_ID);

        assertEquals("⚠️ 提交编辑申请后库里不应有任何变化（先审后改）",
                "这一段稍后要被清空", descriptionOf(id));

        approveCategory(id);

        assertNull("⚠️ 描述应被真正清空为 NULL —— 若这里是「这一段稍后要被清空」，"
                + "说明 approve 的 UPDATE 分支用了 updateById，NOT_NULL 策略把 null 跳过了",
                descriptionOf(id));
        assertEquals("sortNo 传 null 应归 0", Integer.valueOf(0), sortNoOf(id));
        System.out.println("[S24] 提交不改库 → 审批后描述清空为 NULL、sort_no 归 0");
    }

    @Test
    public void testUpdateRejectsParentChange() {
        Long id = categoryService.createCategory(dto(uniqueName("S24拒绝改父级"), 0L), EDITOR_ID);
        CategorySaveDTO update = dto(uniqueName("S24拒绝改父级-new"), TOP_CATEGORY_ID);

        try {
            categoryService.updateCategory(id, update, EDITOR_ID);
            fail("调整父级应当被明确拒绝（400），而不是静默忽略");
        } catch (BusinessException e) {
            assertEquals(ErrorCode.PARAM_ERROR.getCode(), e.getCode());
            System.out.println("[S24] 改父级被拒：" + e.getMessage());
        }
        // 名字也不该被改掉（整条请求被拒，不留半成品）
        assertEquals("请求被拒时不应发生部分更新", Long.valueOf(0L), parentIdOf(id));
    }

    @Test
    public void testUpdateKeepsOwnNameAllowed() {
        String name = uniqueName("S24只改排序");
        // 同前一条：先批掉 CREATE 单，否则 update 会撞"已有待审批单"
        Long id = createApproved(name, 0L);
        CategorySaveDTO update = new CategorySaveDTO();
        update.setCategoryName(name);      // 名字没改
        update.setParentId(0L);
        update.setSortNo(99);
        // 不应被判为"与自己重名"
        categoryService.updateCategory(id, update, EDITOR_ID);
        approveCategory(id);
        assertEquals(Integer.valueOf(99), sortNoOf(id));
        System.out.println("[S24] 不改名只改排序通过 —— 重名检查正确排除了自己");
    }

    // ==================== 三、启停用 ====================

    @Test
    public void testChangeStatusRejectsWhenHasChildren() {
        // 父级必须先批准（否则它自己还是待审批，连挂子级都不行）
        Long parentId = createApproved(uniqueName("S24停用有子级"), 0L);
        categoryService.createCategory(dto(uniqueName("S24它的子级"), parentId), EDITOR_ID);

        try {
            // 4 = DISABLE（停用申请）
            categoryService.submitStatusChange(parentId, 4, EDITOR_ID);
            fail("有子分类时不应允许提交停用申请");
        } catch (BusinessException e) {
            assertEquals(ErrorCode.CATEGORY_HAS_CHILDREN.getCode(), e.getCode());
            System.out.println("[S24] 停用有子级的分类被拒：" + e.getMessage());
        }
        assertEquals("被拒后状态不应变化", Integer.valueOf(2), statusOf(parentId));
        assertNoPendingApply(parentId);
    }

    @Test
    public void testChangeStatusRoundTrip() {
        Long id = createApproved(uniqueName("S24启停"), 0L);
        assertEquals("审批通过后应为已启用(2)", Integer.valueOf(2), statusOf(id));

        // ⚠️ 阶段 3-F：启停用不再是"一调就变"，而是"提申请 → 审批 → 变"。
        //    这三段必须分开断言，否则测不出"申请提交了但审批没生效"。
        categoryService.submitStatusChange(id, 4, EDITOR_ID);
        assertEquals("⚠️ 提交申请后状态不应立刻变化（这正是先审后改的语义）",
                Integer.valueOf(2), statusOf(id));
        approveCategory(id);
        assertEquals("审批后应为已停用(4)", Integer.valueOf(4), statusOf(id));

        categoryService.submitStatusChange(id, 3, EDITOR_ID);
        approveCategory(id);
        assertEquals("再审批后应回到已启用(2)", Integer.valueOf(2), statusOf(id));
        System.out.println("[S24] 已启用(2) → 申请停用 → 审批 → 已停用(4) → 申请启用 → 审批 → 2 往返正常");

        // 另一条守护：传 ChangeTypeEnum 的 1/2/5（新增/编辑/删除）必须被拒
        try {
            categoryService.submitStatusChange(id, 5, EDITOR_ID);
            fail("启停申请只接受 3/4，传 5（删除）应当被拒");
        } catch (BusinessException e) {
            assertEquals(ErrorCode.PARAM_ERROR.getCode(), e.getCode());
            System.out.println("[S24] 启停申请传非法类型被拒：" + e.getMessage());
        }

        // 再一条：已是目标状态时不许重复申请（否则审批列表全是空申请）
        try {
            categoryService.submitStatusChange(id, 3, EDITOR_ID);
            fail("已是启用态再申请启用应当被拒");
        } catch (BusinessException e) {
            assertEquals(ErrorCode.PARAM_ERROR.getCode(), e.getCode());
            System.out.println("[S24] 重复启停申请被拒：" + e.getMessage());
        }
    }

    // ==================== 四、删除 ====================

    @Test
    public void testDeleteRejectsWhenHasChildren() {
        // 父级要先批准才能挂子级（见 createApproved）
        Long parentId = createApproved(uniqueName("S24删有子级"), 0L);
        categoryService.createCategory(dto(uniqueName("S24删它的子级"), parentId), EDITOR_ID);

        try {
            categoryService.deleteCategory(parentId, EDITOR_ID);
            fail("有子分类时不应允许删除");
        } catch (BusinessException e) {
            assertEquals(ErrorCode.CATEGORY_HAS_CHILDREN.getCode(), e.getCode());
        }
        assertEquals("被拒后不应被逻辑删除", Integer.valueOf(0), deletedOf(parentId));
    }

    @Test
    public void testDeleteRejectsWhenArticlesExist() {
        // ⚠️ 用叶子分类 12（实测 7 篇）而不是顶级分类 1 ——
        //    实测：种子文章全部挂在二级分类上，分类 1 下 0 篇。
        //    这条断言前半段顺便兜住"基线数据被破坏"。
        Long articles = articleMapper.selectCount(Wrappers.<CmsArticle>lambdaQuery()
                .eq(CmsArticle::getCategoryId, LEAF_CATEGORY_WITH_ARTICLES));
        assertTrue("基线数据异常：分类 " + LEAF_CATEGORY_WITH_ARTICLES + " 下应当有种子文章", articles > 0);

        try {
            categoryService.deleteCategory(LEAF_CATEGORY_WITH_ARTICLES, EDITOR_ID);
            fail("有文章引用的分类不应允许删除");
        } catch (BusinessException e) {
            assertEquals(ErrorCode.CATEGORY_HAS_ARTICLES.getCode(), e.getCode());
            System.out.println("[S24] 有文章的分类删除被拒：" + e.getMessage());
        }
        assertEquals("被拒后不应被逻辑删除", Integer.valueOf(0), deletedOf(LEAF_CATEGORY_WITH_ARTICLES));
    }

    /**
     * ⚠️ 本用例钉住第二个静默失效陷阱：<b>逻辑删除要自己补审计列</b>。
     *
     * <p>阶段 3-F 起删除也是"先审后删"，真正落库在 {@code approve} 的
     * {@code DELETE} 分支。B 原来那里用的是 {@code deleteById} ——
     * 生成的 SQL 只有 {@code SET deleted = 1}，{@code update_by} / {@code update_time}
     * 一个都不写，于是"谁删的"永远查不到，而审批会显示"已通过"。
     * 本用例断言审批后审计列确实被写上。
     */
    @Test
    public void testDeleteWritesAuditColumns() {
        Long id = createApproved(uniqueName("S24删并留痕"), 0L);

        categoryService.deleteCategory(id, EDITOR_ID);
        assertEquals("⚠️ 提交删除申请后不应立刻被删（先审后改）",
                Integer.valueOf(0), deletedOf(id));

        approveCategory(id);

        assertEquals("审批通过后应被逻辑删除", Integer.valueOf(1), deletedOf(id));
        // ⚠️ 注意这个值是<b>审批人</b>（ADMIN_ID=4）而不是申请人（EDITOR_ID=2）。
        //    这是"先审后改"带来的口径变化，也是它正确的地方：
        //    库表上的 update_by 回答的是"谁让这行数据变成现在这样" ——
        //    是审批人点了通过。申请人记在 cms_category_audit_log.applicant_id 里。
        //    若这里断言 2，说明有人把"申请人"当成了"执行人"写进 update_by，
        //    那追责时就找不到真正的执行者了。
        assertEquals("⚠️ update_by 必须是审批人 —— 若为 null 说明用了 MP 的 deleteById；"
                        + "若为 2 说明把申请人当执行人写了",
                ADMIN_ID, updateByOf(id));
        assertNotNull("⚠️ update_time 必须被写入", updateTimeOf(id));
        System.out.println("[S24] 审批删除留下痕迹：deleted=1, update_by=" + updateByOf(id) + "（审批人）");
    }

    @Test
    public void testDeleteThenNotVisibleInList() {
        String name = uniqueName("S24删后不可见");
        Long id = createApproved(name, 0L);

        categoryService.deleteCategory(id, EDITOR_ID);

        CategoryQueryDTO query = new CategoryQueryDTO();
        query.setCategoryName(name);
        assertEquals("⚠️ 只是提交了删除申请，审批前列表里仍应看得到",
                1, categoryService.pageCategories(query).getTotal().intValue());

        approveCategory(id);

        assertEquals("审批后列表应查不到", 0, categoryService.pageCategories(query).getTotal().intValue());

        try {
            categoryService.getCategory(id);
            fail("逻辑删除后按 id 查详情应报 12001");
        } catch (BusinessException e) {
            assertEquals(ErrorCode.CATEGORY_NOT_FOUND.getCode(), e.getCode());
        }
        System.out.println("[S24] 申请期可见 → 审批后列表 0 条、详情 12001");
    }

    // ==================== 五、查询 ====================

    @Test
    public void testGetCategoryFillsArticleCountAndStatusDesc() {
        // 详情接口要能回填三样东西：状态中文、状态颜色、文章数（实时 COUNT，不是缓存列）
        CategoryVO vo = categoryService.getCategory(LEAF_CATEGORY_WITH_ARTICLES);
        assertNotNull(vo);
        assertEquals("后端开发", vo.getCategoryName());   // 种子 id=12 的名字
        // ⚠️ 5 态口径下 id=12 的 status=2 → "已启用"（A 旧的 2 态文案是"启用"）
        assertEquals("已启用", vo.getStatusDesc());
        assertEquals("success", vo.getStatusColor());
        assertNotNull("应带上文章数", vo.getArticleCount());
        assertTrue("分类 " + LEAF_CATEGORY_WITH_ARTICLES + " 下应当有文章（回填未生效会是 0）",
                vo.getArticleCount() > 0);
        System.out.println("[S24] 分类详情：name=" + vo.getCategoryName()
                + " statusDesc=" + vo.getStatusDesc()
                + " statusColor=" + vo.getStatusColor()
                + " articleCount=" + vo.getArticleCount());
    }

    @Test
    public void testTopLevelCategoryHasZeroDirectArticles() {
        // ⚠️ 把"文章只挂叶子分类"这条业务事实钉成断言：
        //    顶级分类的文章数应当为 0（它只是聚合容器）。
        //    若哪天有人往顶级分类挂文章，这条会失败并提示口径变化 —— 这正是我们想知道的。
        CategoryVO top = categoryService.getCategory(TOP_CATEGORY_ID);
        assertEquals("技术资讯", top.getCategoryName());
        assertEquals("实测：种子文章全部挂二级分类，顶级分类直接挂载数应为 0",
                Long.valueOf(0L), top.getArticleCount());
        System.out.println("[S24] 顶级分类「" + top.getCategoryName() + "」直接挂载文章数 = "
                + top.getArticleCount() + "（文章只挂叶子分类）");
    }

    @Test
    public void testPageFiltersByParentIdZeroMeansTopLevel() {
        CategoryQueryDTO query = new CategoryQueryDTO();
        query.setParentId(0L);
        query.setSize(100);
        List<CategoryVO> records = categoryService.pageCategories(query).getRecords();
        assertTrue("应当有顶级分类", !records.isEmpty());
        for (CategoryVO vo : records) {
            // ⚠️ 这条断言钉住"parentId=0 是有效筛选值"这个语义：
            //    若实现里写成 `if (parentId > 0)`，这条会失败（会返回全部而非只看顶级）
            assertEquals("parentId=0 的筛选应当只返回顶级分类",
                    Long.valueOf(0L), vo.getParentId());
        }
        System.out.println("[S24] parentId=0 筛出 " + records.size() + " 个顶级分类");
    }

    @Test
    public void testGetUnknownCategoryReturns12001() {
        try {
            categoryService.getCategory(NOT_EXIST_ID);
            fail("不存在的分类应报 12001");
        } catch (BusinessException e) {
            assertEquals(ErrorCode.CATEGORY_NOT_FOUND.getCode(), e.getCode());
        }
    }

    // ==================== 六、阶段 3-F 新增端点（B 的 children / subtree / search） ====================

    /**
     * {@code listChildren} 只返回<b>直接</b>子节点，不递归。
     *
     * <p>⚠️ 这条断言的意义：若实现里偷懒写成"查所有 level 更大的"或递归了，
     * 前端逐级展开时会把孙子节点也渲染成平级 ——
     * 看起来"数据多了"，实际是树塌了一层。
     */
    @Test
    public void testListChildrenReturnsOnlyDirectChildren() {
        Long parent = createApproved(uniqueName("S24子节点父"), 0L);
        Long child = createApproved(uniqueName("S24子节点"), parent);
        Long grandChild = createApproved(uniqueName("S24孙节点"), child);

        List<CategoryVO> children = categoryService.listChildren(parent);
        assertEquals("只应返回直接子节点（1 个）", 1, children.size());
        assertEquals(child, children.get(0).getId());

        boolean containsGrandChild = false;
        for (CategoryVO vo : children) {
            if (grandChild.equals(vo.getId())) {
                containsGrandChild = true;
            }
        }
        assertTrue("⚠️ 孙节点不应出现在父的直接子节点里（说明实现递归了）", !containsGrandChild);

        // ⚠️ parentId 传 null 按 0 处理（查顶级），不是"不筛选"
        List<CategoryVO> roots = categoryService.listChildren(null);
        assertTrue("不传 parentId 应返回顶级分类", !roots.isEmpty());
        for (CategoryVO vo : roots) {
            assertEquals("不传 parentId 必须只返回顶级分类（parentId=0），"
                            + "若返回了非顶级说明被当成了\"不筛选\"",
                    Long.valueOf(0L), vo.getParentId());
        }
        System.out.println("[S24] children：父的直接子节点 " + children.size()
                + " 个、顶级 " + roots.size() + " 个");
    }

    /**
     * {@code subtree} 返回以指定节点为根的整棵子树，且<b>不越界</b>。
     */
    @Test
    public void testSubtreeContainsDescendantsButNothingOutside() {
        Long root = createApproved(uniqueName("S24子树根"), 0L);
        Long child = createApproved(uniqueName("S24子树子"), root);
        Long grandChild = createApproved(uniqueName("S24子树孙"), child);
        // 另一个不相关的一级分类 —— 它绝不能出现在 root 的子树里
        Long outside = createApproved(uniqueName("S24子树外"), 0L);

        List<CategoryTreeVO> tree = categoryService.subtree(root);
        assertEquals("子树的根应只有一个", 1, tree.size());
        assertEquals(root, tree.get(0).getId());
        assertNotNull("子节点应在子树里", findNode(tree, child));
        assertNotNull("孙节点应在子树里", findNode(tree, grandChild));
        assertNull("⚠️ 不相关的分类不应出现在子树里（说明裁剪没生效）",
                findNode(tree, outside));

        // ⚠️ B 的原始契约：根不存在 → 空列表，不抛 12001。保持它。
        assertTrue("根不存在时应返回空列表而不是报错",
                categoryService.subtree(NOT_EXIST_ID).isEmpty());
        System.out.println("[S24] subtree：含根/子/孙，排除树外分类");
    }

    /**
     * {@code search} 与 {@code pageCategories} <b>筛选口径一致</b>，但<b>不分页</b>。
     */
    @Test
    public void testSearchSharesFilterWithPagingButIgnoresPageSize() {
        CategoryQueryDTO q = new CategoryQueryDTO();
        q.setStatus(2);          // 只查已启用
        q.setSize(1);            // 故意传最小页 —— 若 search 偷偷分页，就只会返回 1 条
        List<CategoryVO> rows = categoryService.search(q);
        assertTrue("种子库里应有多个已启用分类", rows.size() > 1);
        for (CategoryVO vo : rows) {
            assertEquals("status 条件未生效", Integer.valueOf(2), vo.getStatus());
        }

        q.setSize(100);
        int paged = categoryService.pageCategories(q).getTotal().intValue();
        assertEquals("⚠️ search 与 pageCategories 的筛选口径必须一致"
                        + "（两处各写一份条件迟早会分叉）",
                paged, rows.size());
        System.out.println("[S24] search：命中 " + rows.size() + " 条，与分页 total 一致");
    }

    /**
     * 同一分类同时只允许<b>一条</b>待审批单（阶段 3-F 新加的护栏，B 原来没有）。
     *
     * <p>理由见 {@code CategoryServiceImpl#requireNoPendingApply}：
     * 两条并列的申请各自持有过时快照，批完第一条后第二条的 before 已经不对了，
     * 而 DELETE 与 UPDATE 并列时第二条永远批不掉。
     */
    @Test
    public void testSecondApplyRejectedWhileOneIsPending() {
        Long id = categoryService.createCategory(dto(uniqueName("S24排他"), 0L), EDITOR_ID);
        assertEquals("新建应产生一条待审批单", 1L, pendingCount(id));

        try {
            categoryService.updateCategory(id, dto(uniqueName("S24排他-改"), 0L), EDITOR_ID);
            fail("已有待审批单时再提交编辑应当被拒（409）");
        } catch (BusinessException e) {
            assertEquals(ErrorCode.CONFLICT.getCode(), e.getCode());
            System.out.println("[S24] 待审批排他被拒：" + e.getMessage());
        }
        assertEquals("被拒后不应新增流水", 1L, pendingCount(id));

        // 批掉之后就能正常再提交
        approveCategory(id);
        assertEquals("审批后不应再有待审批单", 0L, pendingCount(id));

        categoryService.updateCategory(id, dto(uniqueName("S24排他-改名"), 0L), EDITOR_ID);
        assertEquals("批掉后应能再提交", 1L, pendingCount(id));
        System.out.println("[S24] 排他校验：pending 期间拒绝、批完可再提交");
    }

    // ==================== 私有工具：直接查库（绕过 MP 的逻辑删除包装） ====================

    /** ⚠️ 这些查询刻意<b>不带 {@code deleted = 0}</b>，因为要验证的就是"删除标记本身"。 */
    private Integer levelOf(Long id) {
        return jdbc().queryForObject("SELECT level FROM cms_category WHERE id = ?", Integer.class, id);
    }

    private Long parentIdOf(Long id) {
        Number n = jdbc().queryForObject("SELECT parent_id FROM cms_category WHERE id = ?", Number.class, id);
        return n == null ? null : n.longValue();
    }

    private Integer sortNoOf(Long id) {
        return jdbc().queryForObject("SELECT sort_no FROM cms_category WHERE id = ?", Integer.class, id);
    }

    private String descriptionOf(Long id) {
        return jdbc().queryForObject("SELECT description FROM cms_category WHERE id = ?", String.class, id);
    }

    private Integer statusOf(Long id) {
        return jdbc().queryForObject("SELECT status FROM cms_category WHERE id = ?", Integer.class, id);
    }

    private Integer deletedOf(Long id) {
        return jdbc().queryForObject("SELECT deleted FROM cms_category WHERE id = ?", Integer.class, id);
    }

    private Long updateByOf(Long id) {
        Number n = jdbc().queryForObject("SELECT update_by FROM cms_category WHERE id = ?", Number.class, id);
        return n == null ? null : n.longValue();
    }

    private Object updateTimeOf(Long id) {
        return jdbc().queryForObject("SELECT update_time FROM cms_category WHERE id = ?", Object.class, id);
    }

    /** 在树里按 id 深度优先找节点。 */
    private CategoryTreeVO findNode(List<CategoryTreeVO> nodes, Long id) {
        if (nodes == null) {
            return null;
        }
        for (CategoryTreeVO node : nodes) {
            if (id.equals(node.getId())) {
                return node;
            }
            CategoryTreeVO found = findNode(node.getChildren(), id);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** 保留给"用 mapper 直接查"的用例（当前未用到，但避免 import 被误删后编译失败）。 */
    @SuppressWarnings("unused")
    private CmsCategory selectById(Long id) {
        return categoryMapper.selectById(id);
    }
}
