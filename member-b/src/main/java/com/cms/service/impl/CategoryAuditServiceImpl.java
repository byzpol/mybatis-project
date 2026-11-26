package com.cms.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.cms.common.context.UserContext;
import com.cms.common.exception.BusinessException;
import com.cms.dto.ChangeSnapshot;
import com.cms.entity.Category;
import com.cms.entity.CategoryAuditLog;
import com.cms.enums.AuditResultEnum;
import com.cms.enums.ChangeTypeEnum;
import com.cms.enums.CategoryStatusEnum;
import com.cms.mapper.CategoryAuditLogMapper;
import com.cms.mapper.CategoryMapper;
import com.cms.service.CategoryAuditService;
import com.cms.util.JsonUtils;
import com.cms.util.TreeUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;

/**
 * 分类变更审批实现。
 *
 * <p>审批通过时读取快照让变更真正生效并流转状态；驳回时按快照恢复，
 * 数据始终不被非法直接修改。审批动作回写审批人、结论、意见与时间，
 * 留痕永久保存。</p>
 */
@Service
public class CategoryAuditServiceImpl implements CategoryAuditService {

    private final CategoryMapper categoryMapper;

    private final CategoryAuditLogMapper auditLogMapper;

    public CategoryAuditServiceImpl(CategoryMapper categoryMapper,
                                    CategoryAuditLogMapper auditLogMapper) {
        this.categoryMapper = categoryMapper;
        this.auditLogMapper = auditLogMapper;
    }

    @Override
    public IPage<CategoryAuditLog> pagePending(int page, int size) {
        Page<CategoryAuditLog> p = new Page<>(page, size);
        return auditLogMapper.selectPage(p, new LambdaQueryWrapper<CategoryAuditLog>()
                .eq(CategoryAuditLog::getAuditResult, AuditResultEnum.PENDING.getCode())
                .orderByAsc(CategoryAuditLog::getApplyTime));
    }

    @Override
    public IPage<CategoryAuditLog> pageHistory(int page, int size) {
        Page<CategoryAuditLog> p = new Page<>(page, size);
        return auditLogMapper.selectPage(p, new LambdaQueryWrapper<CategoryAuditLog>()
                .orderByDesc(CategoryAuditLog::getApplyTime));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void approve(Long logId, String opinion) {
        CategoryAuditLog log = mustGetPending(logId);
        ChangeTypeEnum type = ChangeTypeEnum.getByCode(log.getChangeType());
        ChangeSnapshot snapshot = JsonUtils.fromJson(log.getChangeSnapshot(), ChangeSnapshot.class);
        Category category = categoryMapper.selectById(log.getCategoryId());
        if (category == null) {
            throw new BusinessException("关联分类不存在，无法审批");
        }

        switch (type) {
            case CREATE:
                updateStatus(category.getId(), CategoryStatusEnum.ENABLED.getCode());
                if (!TreeUtils.ROOT_PARENT_ID.equals(category.getParentId())) {
                    updateLeaf(category.getParentId(), 0);
                }
                break;
            case UPDATE:
                Category after = snapshot.getAfter();
                after.setId(category.getId());
                after.setStatus(CategoryStatusEnum.ENABLED.getCode());
                categoryMapper.updateById(after);
                break;
            case DELETE:
                Long pid = category.getParentId();
                categoryMapper.deleteById(category.getId());
                if (!TreeUtils.ROOT_PARENT_ID.equals(pid)) {
                    Long sibling = countByParent(pid);
                    updateLeaf(pid, (sibling == null || sibling == 0) ? 1 : 0);
                }
                break;
            case ENABLE:
                updateStatus(category.getId(), CategoryStatusEnum.ENABLED.getCode());
                break;
            case DISABLE:
                updateStatus(category.getId(), CategoryStatusEnum.DISABLED.getCode());
                break;
            default:
                throw new BusinessException("未知变更类型");
        }
        finishLog(log, AuditResultEnum.APPROVED, opinion);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void reject(Long logId, String opinion) {
        if (opinion == null || opinion.trim().isEmpty()) {
            throw new BusinessException("驳回时必须填写审批意见");
        }
        CategoryAuditLog log = mustGetPending(logId);
        ChangeTypeEnum type = ChangeTypeEnum.getByCode(log.getChangeType());
        ChangeSnapshot snapshot = JsonUtils.fromJson(log.getChangeSnapshot(), ChangeSnapshot.class);
        Category category = categoryMapper.selectById(log.getCategoryId());
        if (category == null) {
            throw new BusinessException("关联分类不存在，无法审批");
        }

        switch (type) {
            case CREATE:
                // 从未生效，逻辑删除占位记录
                categoryMapper.deleteById(category.getId());
                break;
            case UPDATE:
            case DELETE:
                // 原数据未改/未删，置已驳回
                updateStatus(category.getId(), CategoryStatusEnum.REJECTED.getCode());
                break;
            case ENABLE:
            case DISABLE:
                // 恢复申请前状态
                updateStatus(category.getId(), snapshot.getBefore().getStatus());
                break;
            default:
                throw new BusinessException("未知变更类型");
        }
        finishLog(log, AuditResultEnum.REJECTED, opinion);
    }

    /* ==================== 私有辅助方法 ==================== */

    /** 取出待审批记录，已处理或不存在均报错，防止重复审批 */
    private CategoryAuditLog mustGetPending(Long logId) {
        CategoryAuditLog log = auditLogMapper.selectById(logId);
        if (log == null) {
            throw new BusinessException("审批记录不存在");
        }
        if (!AuditResultEnum.PENDING.getCode().equals(log.getAuditResult())) {
            throw new BusinessException("该审批记录已处理，不能重复审批");
        }
        return log;
    }

    /** 回写审批结论、审批人、意见与时间 */
    private void finishLog(CategoryAuditLog log, AuditResultEnum result, String opinion) {
        log.setAuditResult(result.getCode());
        log.setAuditOpinion(opinion);
        log.setApproverId(UserContext.getUserId());
        log.setApproverName(UserContext.getUserName());
        log.setAuditTime(new Date());
        auditLogMapper.updateById(log);
    }

    private void updateStatus(Long id, Integer status) {
        Category c = new Category();
        c.setId(id);
        c.setStatus(status);
        categoryMapper.updateById(c);
    }

    private void updateLeaf(Long id, Integer isLeaf) {
        Category c = new Category();
        c.setId(id);
        c.setIsLeaf(isLeaf);
        categoryMapper.updateById(c);
    }

    private Long countByParent(Long parentId) {
        return categoryMapper.selectCount(new LambdaQueryWrapper<Category>()
                .eq(Category::getParentId, parentId));
    }
}
