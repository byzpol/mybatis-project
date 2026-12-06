package com.lab.cms.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lab.cms.common.context.UserContext;
import com.lab.cms.common.enums.CategoryAuditResultEnum;
import com.lab.cms.common.enums.CategoryStatusEnum;
import com.lab.cms.common.enums.ChangeTypeEnum;
import com.lab.cms.common.exception.BusinessException;
import com.lab.cms.common.exception.ErrorCode;
import com.lab.cms.common.result.PageResult;
import com.lab.cms.dto.ChangeSnapshot;
import com.lab.cms.entity.CmsCategory;
import com.lab.cms.entity.CmsCategoryAuditLog;
import com.lab.cms.mapper.CmsCategoryAuditLogMapper;
import com.lab.cms.mapper.CmsCategoryMapper;
import com.lab.cms.service.CategoryAuditService;
import com.lab.cms.util.JsonUtils;
import com.lab.cms.util.TreeUtils;
import com.lab.cms.vo.CategoryAuditLogVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 分类变更审批实现。
 *
 * <p>来源：B 的 {@code com.cms.service.impl.CategoryAuditServiceImpl}，
 * 迁包 + 适配合并工程的实体（{@code Category} → {@link CmsCategory}）、
 * 分页返回类型（{@code IPage} → {@link PageResult}）与枚举
 * （{@code AuditResultEnum} → {@link CategoryAuditResultEnum}）。
 *
 * <h2>核心约定：审批通过 = 按快照落地；驳回 = 什么都不改</h2>
 * <p>申请阶段<b>不动</b> {@code cms_category} 的业务字段，
 * 只写一条 {@code audit_result = 0} 的流水。所以：
 * <ul>
 *   <li>驳回时，库里本来就是干净的 —— 除了"新建"这种例外
 *       （新建时插了一条占位记录，驳回要把它删掉）；</li>
 *   <li>通过时才真正执行变更。</li>
 * </ul>
 *
 * <h2>⚠️ 本类只处理"新建"这一种真实场景</h2>
 * <p>合并工程里只有 {@code CategoryServiceImpl#createCategory} 会写审批单
 * （见 {@link CategoryAuditService} 类注释的 D-03 说明）。
 * 但 {@code approve/reject} 的 switch <b>完整保留了 B 的 5 种分支</b>：
 * 将来要开"编辑/删除也审批"，不用改这里，只要在对应 Service 方法里补一行写 log。
 *
 * <h2>⚠️ 幂等：同一个 logId 不能批两次</h2>
 * <p>{@link #mustGetPending} 会检查 {@code audit_result} 是否仍为 0。
 * 前端重复点击、或两个人同时点，第二次会收到"该审批记录已处理"。
 * 这是<b>业务层</b>的防重，不是数据库锁 —— 极端并发下仍可能两个请求都读到 0。
 * 课程项目只有单人审批，接受；
 * 要彻底解决需要 {@code UPDATE ... WHERE audit_result = 0} 再判影响行数。
 */
@Service
public class CategoryAuditServiceImpl implements CategoryAuditService {

    private static final Logger log = LoggerFactory.getLogger(CategoryAuditServiceImpl.class);

    private final CmsCategoryMapper categoryMapper;

    private final CmsCategoryAuditLogMapper auditLogMapper;

    public CategoryAuditServiceImpl(CmsCategoryMapper categoryMapper,
                                    CmsCategoryAuditLogMapper auditLogMapper) {
        this.categoryMapper = categoryMapper;
        this.auditLogMapper = auditLogMapper;
    }

    /* ==================== 查询 ==================== */

    @Override
    public PageResult<CategoryAuditLogVO> pagePending(int page, int size) {
        Page<CmsCategoryAuditLog> p = new Page<>(page, size);
        Page<CmsCategoryAuditLog> result = auditLogMapper.selectPage(p,
                new LambdaQueryWrapper<CmsCategoryAuditLog>()
                        .eq(CmsCategoryAuditLog::getAuditResult, CategoryAuditResultEnum.PENDING.getCode())
                        .orderByAsc(CmsCategoryAuditLog::getApplyTime));
        return toPageResult(result);
    }

    @Override
    public PageResult<CategoryAuditLogVO> pageHistory(int page, int size) {
        Page<CmsCategoryAuditLog> p = new Page<>(page, size);
        Page<CmsCategoryAuditLog> result = auditLogMapper.selectPage(p,
                new LambdaQueryWrapper<CmsCategoryAuditLog>()
                        .orderByDesc(CmsCategoryAuditLog::getApplyTime));
        return toPageResult(result);
    }

    /* ==================== 审批动作 ==================== */

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void approve(Long logId, String opinion, Long operatorId) {
        CmsCategoryAuditLog auditLog = mustGetPending(logId);
        ChangeTypeEnum type = ChangeTypeEnum.getByCode(auditLog.getChangeType());
        if (type == null) {
            throw new BusinessException("未知变更类型：" + auditLog.getChangeType());
        }
        ChangeSnapshot snapshot = JsonUtils.fromJson(auditLog.getChangeSnapshot(), ChangeSnapshot.class);
        CmsCategory category = categoryMapper.selectById(auditLog.getCategoryId());
        if (category == null) {
            throw new BusinessException(ErrorCode.CATEGORY_NOT_FOUND, "关联分类不存在，无法审批");
        }

        switch (type) {
            case CREATE:
                // 占位记录转正：待审批 → 已启用
                updateStatus(category.getId(), CategoryStatusEnum.ENABLED.getCode(), operatorId);
                // 有了子分类，父级不再是末级
                if (!TreeUtils.ROOT_PARENT_ID.equals(category.getParentId())) {
                    updateLeaf(category.getParentId(), 0, operatorId);
                }
                break;
            case UPDATE:
                CmsCategory after = snapshot == null ? null : snapshot.getAfter();
                if (after == null) {
                    throw new BusinessException("变更快照缺失，无法执行编辑");
                }
                // ⚠️ 阶段 3-F 改写了这里，修掉 B 的两个问题：
                //   ① 原来用 updateById(after)：MP 的 NOT_NULL 策略会跳过
                //      description=null，于是"把描述清空"审批通过后仍是旧值，
                //      而审批状态显示"已通过" —— 最坏的一种失败。
                //   ② 原来强制 after.setStatus(ENABLED)：给一个"已停用"的分类
                //      改个名字，审批通过后它被顺手激活了。
                // 现在：显式列列（null 也写），status 一个字都不碰。
                requireNameUniqueOnApprove(category.getId(), after);
                int rows = categoryMapper.update(null, Wrappers.<CmsCategory>lambdaUpdate()
                        .set(CmsCategory::getCategoryCode, after.getCategoryCode())
                        .set(CmsCategory::getCategoryName, after.getCategoryName())
                        .set(CmsCategory::getSortNo, after.getSortNo())
                        .set(CmsCategory::getDescription, after.getDescription())
                        .set(CmsCategory::getUpdateBy, operatorId)
                        .set(CmsCategory::getUpdateTime, LocalDateTime.now())
                        .eq(CmsCategory::getId, category.getId()));
                if (rows == 0) {
                    throw new BusinessException(ErrorCode.CATEGORY_NOT_FOUND);
                }
                break;
            case DELETE:
                Long pid = category.getParentId();
                // ⚠️ 不用 deleteById：它生成的 SET 里只有 deleted = 1，
                //    看不出是谁在什么时候删的。显式补两列。
                int delRows = categoryMapper.update(null, Wrappers.<CmsCategory>lambdaUpdate()
                        .setSql("deleted = 1")
                        .set(CmsCategory::getUpdateBy, operatorId)
                        .set(CmsCategory::getUpdateTime, LocalDateTime.now())
                        .eq(CmsCategory::getId, category.getId()));
                if (delRows == 0) {
                    throw new BusinessException(ErrorCode.CATEGORY_NOT_FOUND);
                }
                if (!TreeUtils.ROOT_PARENT_ID.equals(pid)) {
                    Long sibling = countByParent(pid);
                    updateLeaf(pid, (sibling == null || sibling == 0) ? 1 : 0, operatorId);
                }
                break;
            case ENABLE:
                updateStatus(category.getId(), CategoryStatusEnum.ENABLED.getCode(), operatorId);
                break;
            case DISABLE:
                updateStatus(category.getId(), CategoryStatusEnum.DISABLED.getCode(), operatorId);
                break;
            default:
                throw new BusinessException("未知变更类型");
        }
        finishLog(auditLog, CategoryAuditResultEnum.APPROVED, opinion, operatorId);
        log.info("分类审批通过 | logId={} | categoryId={} | type={} | 审批人={}",
                logId, category.getId(), type.getDesc(), operatorId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void reject(Long logId, String opinion, Long operatorId) {
        if (opinion == null || opinion.trim().isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "驳回时必须填写审批意见");
        }
        CmsCategoryAuditLog auditLog = mustGetPending(logId);
        ChangeTypeEnum type = ChangeTypeEnum.getByCode(auditLog.getChangeType());
        if (type == null) {
            throw new BusinessException("未知变更类型：" + auditLog.getChangeType());
        }
        ChangeSnapshot snapshot = JsonUtils.fromJson(auditLog.getChangeSnapshot(), ChangeSnapshot.class);
        CmsCategory category = categoryMapper.selectById(auditLog.getCategoryId());
        if (category == null) {
            throw new BusinessException(ErrorCode.CATEGORY_NOT_FOUND, "关联分类不存在，无法审批");
        }

        switch (type) {
            case CREATE:
                // 从未生效过，把占位记录逻辑删除即可（不是物理删，留痕）
                categoryMapper.deleteById(category.getId());
                break;
            case UPDATE:
            case DELETE:
                // 原数据本来就没改/没删，只需把状态标成已驳回
                updateStatus(category.getId(), CategoryStatusEnum.REJECTED.getCode(), operatorId);
                break;
            case ENABLE:
            case DISABLE:
                // 恢复申请前的状态；快照缺 before 时退化为"已启用"，不让数据停在中间态
                Integer before = (snapshot == null || snapshot.getBefore() == null)
                        ? CategoryStatusEnum.ENABLED.getCode()
                        : snapshot.getBefore().getStatus();
                updateStatus(category.getId(), before, operatorId);
                break;
            default:
                throw new BusinessException("未知变更类型");
        }
        finishLog(auditLog, CategoryAuditResultEnum.REJECTED, opinion, operatorId);
        log.info("分类审批驳回 | logId={} | categoryId={} | type={} | 审批人={} | 意见={}",
                logId, category.getId(), type.getDesc(), operatorId, opinion);
    }

    /* ==================== 私有辅助 ==================== */

    /**
     * 取出待审批记录；不存在或已处理都报错，防止重复审批。
     */
    private CmsCategoryAuditLog mustGetPending(Long logId) {
        CmsCategoryAuditLog auditLog = auditLogMapper.selectById(logId);
        if (auditLog == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "审批记录不存在");
        }
        if (!CategoryAuditResultEnum.isPending(auditLog.getAuditResult())) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "该审批记录已处理（当前结论：" + CategoryAuditResultEnum.descOf(auditLog.getAuditResult())
                            + "），不能重复审批");
        }
        return auditLog;
    }

    /**
     * 回写审批结论、审批人、意见与时间。
     *
     * <p>⚠️ 只 set 这几个字段，其余（申请人、快照、申请时间）原样不动 ——
     * 审批留痕的价值就在于"申请内容与审批结论各自独立、谁都不能改对方"。
     */
    private void finishLog(CmsCategoryAuditLog auditLog, CategoryAuditResultEnum result,
                           String opinion, Long operatorId) {
        auditLog.setAuditResult(result.getCode());
        auditLog.setAuditOpinion(opinion);
        auditLog.setApproverId(operatorId);
        auditLog.setApproverName(UserContext.getNickname());
        auditLog.setAuditTime(LocalDateTime.now());
        auditLogMapper.updateById(auditLog);
    }

    /**
     * 改状态并<b>显式补审计列</b>。
     *
     * <p>⚠️ 阶段 3-F 之前这里用 {@code updateById(patch)}，生成的 SQL 只有
     * {@code SET status = ?} —— {@code update_by} / {@code update_time} 一个都不写。
     * 后果是"这条分类是谁批的、什么时候变成启用的"在 {@code cms_category} 上查不到，
     * 只能反推 {@code cms_category_audit_log}。既然一样要查，就不要让主表信息残缺。
     */
    private void updateStatus(Long id, Integer status, Long operatorId) {
        categoryMapper.update(null, Wrappers.<CmsCategory>lambdaUpdate()
                .set(CmsCategory::getStatus, status)
                .set(CmsCategory::getUpdateBy, operatorId)
                .set(CmsCategory::getUpdateTime, LocalDateTime.now())
                .eq(CmsCategory::getId, id));
    }

    private void updateLeaf(Long id, Integer isLeaf, Long operatorId) {
        categoryMapper.update(null, Wrappers.<CmsCategory>lambdaUpdate()
                .set(CmsCategory::getIsLeaf, isLeaf)
                .set(CmsCategory::getUpdateBy, operatorId)
                .set(CmsCategory::getUpdateTime, LocalDateTime.now())
                .eq(CmsCategory::getId, id));
    }

    private Long countByParent(Long parentId) {
        return categoryMapper.selectCount(new LambdaQueryWrapper<CmsCategory>()
                .eq(CmsCategory::getParentId, parentId));
    }

    /**
     * 审批通过"编辑"申请时<b>再校验一次</b>同级重名。
     *
     * <p>提交时已经校验过，为什么还要校验：提交到审批之间可能隔几个小时，
     * 这期间别人可能在同一父级下建了同名分类（经典 TOCTOU）。
     * 不校验的后果不是"多点脏数据"那么简单 ——
     * {@code CategoryServiceImpl#requireNameUnique} 会在<b>下次编辑</b>时拦住它，
     * 于是那个分类从此改不了名：每次提交都报"同级下已存在同名分类「它自己的名字」"。
     * 用户看到的是"我改我自己的名字，说我重名"，没人能想明白。
     *
     * <p>⚠️ 校验对象是<b>快照里的 after</b>，不是"库里现在的值"：
     * 审批的就是申请人当时提交的那一份，库里现在的值可能是别人刚改的。
     */
    private void requireNameUniqueOnApprove(Long categoryId, CmsCategory after) {
        Long dup = categoryMapper.selectCount(Wrappers.<CmsCategory>lambdaQuery()
                .eq(CmsCategory::getParentId, after.getParentId())
                .eq(CmsCategory::getCategoryName, after.getCategoryName())
                .ne(CmsCategory::getId, categoryId));
        if (dup != null && dup > 0) {
            throw new BusinessException(ErrorCode.CATEGORY_NAME_DUPLICATE,
                    "审批时发现同级下已存在同名分类「" + after.getCategoryName()
                            + "」（提交后有人建了同名分类），请驳回并让申请人改名后重新提交");
        }
    }

    /* ==================== 分页结果组装 ==================== */

    /**
     * 实体分页 → VO 分页。
     *
     * <p>⚠️ 分类名称要额外查一次：一次 {@code selectBatchIds} 把本页涉及的分类
     * 全部捞出来建 Map，而不是每行查一次（10 行就是 11 次 SQL 的经典 N+1）。
     *
     * <p>⚠️ 分类可能已被逻辑删除（驳回"新建"时就是这么干的），
     * {@code selectBatchIds} 查不到它。此时名称显示"（已删除）"而不是 null ——
     * 否则页面上会出现一行空白，看着像前端渲染坏了。
     */
    private PageResult<CategoryAuditLogVO> toPageResult(Page<CmsCategoryAuditLog> page) {
        List<CmsCategoryAuditLog> records = page.getRecords();
        if (records == null || records.isEmpty()) {
            return PageResult.empty(page.getCurrent(), page.getSize());
        }

        Set<Long> categoryIds = records.stream()
                .map(CmsCategoryAuditLog::getCategoryId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, String> nameMap;
        if (categoryIds.isEmpty()) {
            nameMap = Collections.emptyMap();
        } else {
            nameMap = categoryMapper.selectBatchIds(categoryIds).stream()
                    .collect(Collectors.toMap(CmsCategory::getId, CmsCategory::getCategoryName, (a, b) -> a));
        }

        List<CategoryAuditLogVO> vos = records.stream()
                .map(item -> toVO(item, nameMap.get(item.getCategoryId())))
                .collect(Collectors.toList());

        return new PageResult<>(vos, page.getTotal(), page.getCurrent(), page.getSize());
    }

    private CategoryAuditLogVO toVO(CmsCategoryAuditLog src, String categoryName) {
        CategoryAuditLogVO vo = new CategoryAuditLogVO();
        vo.setId(src.getId());
        vo.setCategoryId(src.getCategoryId());
        vo.setCategoryName(categoryName == null ? "（已删除）" : categoryName);
        vo.setChangeType(src.getChangeType());
        vo.setChangeTypeDesc(ChangeTypeEnum.descOf(src.getChangeType()));
        vo.setApplicantId(src.getApplicantId());
        vo.setApplicantName(src.getApplicantName());
        vo.setApproverId(src.getApproverId());
        vo.setApproverName(src.getApproverName());
        vo.setAuditResult(src.getAuditResult());
        vo.setAuditResultDesc(CategoryAuditResultEnum.descOf(src.getAuditResult()));
        vo.setAuditOpinion(src.getAuditOpinion());
        vo.setApplyTime(src.getApplyTime());
        vo.setAuditTime(src.getAuditTime());
        return vo;
    }
}
