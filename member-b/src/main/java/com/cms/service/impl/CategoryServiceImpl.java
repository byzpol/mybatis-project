package com.cms.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cms.common.context.UserContext;
import com.cms.common.exception.BusinessException;
import com.cms.dto.CategoryQueryDTO;
import com.cms.dto.CategorySaveDTO;
import com.cms.dto.CategorySortItem;
import com.cms.dto.CategoryStatusDTO;
import com.cms.dto.ChangeSnapshot;
import com.cms.entity.Category;
import com.cms.entity.CategoryAuditLog;
import com.cms.enums.AuditResultEnum;
import com.cms.enums.ChangeTypeEnum;
import com.cms.enums.CategoryStatusEnum;
import com.cms.mapper.CategoryAuditLogMapper;
import com.cms.mapper.CategoryMapper;
import com.cms.service.CategoryService;
import com.cms.util.JsonUtils;
import com.cms.util.TreeUtils;
import com.cms.vo.CategoryTreeVO;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 分类业务实现（先审后改）。
 *
 * <p>提交阶段只做校验、把分类置为待审批并写「前后值快照」，不直接让变更生效；
 * 真正的新增生效、字段修改、删除、启停由 CategoryAuditService 在审批通过时执行，
 * 驳回则按快照恢复。层级与防环校验保证自关联树始终合法。</p>
 */
@Service
public class CategoryServiceImpl implements CategoryService {

    /** 最大允许层级，防止无限嵌套 */
    private static final int MAX_LEVEL = 5;

    private final CategoryMapper categoryMapper;

    private final CategoryAuditLogMapper auditLogMapper;

    public CategoryServiceImpl(CategoryMapper categoryMapper,
                               CategoryAuditLogMapper auditLogMapper) {
        this.categoryMapper = categoryMapper;
        this.auditLogMapper = auditLogMapper;
    }

    @Override
    public Category getById(Long id) {
        return categoryMapper.selectById(id);
    }

    @Override
    public List<Category> listAll() {
        // MP 自动拼接 deleted = 0，逻辑删除数据不返回
        return categoryMapper.selectList(new LambdaQueryWrapper<Category>()
                .orderByAsc(Category::getParentId)
                .orderByAsc(Category::getSortNo));
    }

    @Override
    public List<CategoryTreeVO> tree() {
        List<Category> all = listAll();
        List<CategoryTreeVO> voList = new ArrayList<>(all.size());
        for (Category category : all) {
            CategoryTreeVO vo = new CategoryTreeVO();
            BeanUtils.copyProperties(category, vo);
            vo.setLabel(category.getCategoryName());
            voList.add(vo);
        }
        return TreeUtils.buildTree(voList);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void create(CategorySaveDTO dto) {
        checkCodeUnique(dto.getCategoryCode(), null);

        Long parentId = dto.getParentId();
        int level = resolveLevel(parentId);

        // 先插入待审批占位记录以获得分类ID，审批通过才置为已启用
        Category category = new Category();
        BeanUtils.copyProperties(dto, category);
        category.setId(null);
        category.setLevel(level);
        category.setIsLeaf(1);
        category.setSortNo(dto.getSortNo() == null ? 0 : dto.getSortNo());
        category.setStatus(CategoryStatusEnum.PENDING.getCode());
        categoryMapper.insert(category);

        writeAuditLog(category.getId(), ChangeTypeEnum.CREATE, null, category);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void update(CategorySaveDTO dto) {
        if (dto.getId() == null) {
            throw new BusinessException("编辑分类时ID不能为空");
        }
        Category exist = categoryMapper.selectById(dto.getId());
        if (exist == null) {
            throw new BusinessException("分类不存在或已被删除");
        }
        checkCodeUnique(dto.getCategoryCode(), dto.getId());

        Long newParentId = dto.getParentId();
        boolean moved = !exist.getParentId().equals(newParentId);
        // 移动父节点：防环校验
        if (moved && (newParentId.equals(exist.getId()) || isDescendant(exist.getId(), newParentId))) {
            throw new BusinessException("不能把分类移动到自身或其子级下，会形成循环引用");
        }

        // 构造待生效副本，当前库内字段保持原值，仅置待审批
        Category after = new Category();
        BeanUtils.copyProperties(exist, after);
        after.setCategoryCode(dto.getCategoryCode());
        after.setCategoryName(dto.getCategoryName());
        after.setParentId(newParentId);
        after.setSortNo(dto.getSortNo() == null ? exist.getSortNo() : dto.getSortNo());
        after.setDescription(dto.getDescription());
        if (moved) {
            after.setLevel(resolveLevel(newParentId));
        }
        markPending(exist.getId());
        writeAuditLog(exist.getId(), ChangeTypeEnum.UPDATE, exist, after);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void remove(Long id) {
        Category exist = categoryMapper.selectById(id);
        if (exist == null) {
            throw new BusinessException("分类不存在或已被删除");
        }
        // 有子节点不允许删除
        Long childCount = categoryMapper.selectCount(new LambdaQueryWrapper<Category>()
                .eq(Category::getParentId, id));
        if (childCount != null && childCount > 0) {
            throw new BusinessException("该分类下存在子分类，请先删除子分类");
        }
        // TODO B-08：接入文章占用校验，存在文章引用时禁止删除
        // 不直接删除，置待审批，通过后才逻辑删除
        markPending(id);
        writeAuditLog(id, ChangeTypeEnum.DELETE, exist, null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void batchUpdateSort(List<CategorySortItem> items) {
        if (items == null || items.isEmpty()) {
            throw new BusinessException("排序数据不能为空");
        }
        for (CategorySortItem item : items) {
            if (categoryMapper.selectById(item.getId()) == null) {
                throw new BusinessException("分类不存在，ID=" + item.getId());
            }
            Category update = new Category();
            update.setId(item.getId());
            update.setSortNo(item.getSortNo());
            categoryMapper.updateById(update);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void submitStatusChange(CategoryStatusDTO dto) {
        Category exist = categoryMapper.selectById(dto.getId());
        if (exist == null) {
            throw new BusinessException("分类不存在或已被删除");
        }
        ChangeTypeEnum changeType = ChangeTypeEnum.getByCode(dto.getChangeType());
        if (changeType != ChangeTypeEnum.ENABLE && changeType != ChangeTypeEnum.DISABLE) {
            throw new BusinessException("启停申请的变更类型只能是启用或停用");
        }
        // 待生效副本记录目标状态，当前状态保持，仅置待审批
        Category after = new Category();
        BeanUtils.copyProperties(exist, after);
        after.setStatus(changeType == ChangeTypeEnum.ENABLE
                ? CategoryStatusEnum.ENABLED.getCode()
                : CategoryStatusEnum.DISABLED.getCode());
        markPending(exist.getId());
        writeAuditLog(exist.getId(), changeType, exist, after);
    }

    @Override
    public List<Category> listChildren(Long parentId) {
        // 懒加载：只查直接子节点，前端逐级展开
        return categoryMapper.selectList(new LambdaQueryWrapper<Category>()
                .eq(Category::getParentId, parentId)
                .orderByAsc(Category::getSortNo)
                .orderByAsc(Category::getId));
    }

    @Override
    public List<CategoryTreeVO> subtree(Long rootId) {
        if (categoryMapper.selectById(rootId) == null) {
            return new ArrayList<>();
        }
        // 全量取一次后在内存裁剪，避免递归查库产生 N+1
        List<Category> all = listAll();
        Set<Long> keep = new HashSet<>();
        keep.add(rootId);
        boolean changed = true;
        while (changed) {
            changed = false;
            for (Category c : all) {
                if (keep.contains(c.getParentId()) && keep.add(c.getId())) {
                    changed = true;
                }
            }
        }
        List<CategoryTreeVO> voList = new ArrayList<>();
        for (Category c : all) {
            if (keep.contains(c.getId())) {
                CategoryTreeVO vo = new CategoryTreeVO();
                BeanUtils.copyProperties(c, vo);
                vo.setLabel(c.getCategoryName());
                voList.add(vo);
            }
        }
        return TreeUtils.buildTree(voList);
    }

    @Override
    public List<Category> search(CategoryQueryDTO query) {
        LambdaQueryWrapper<Category> wrapper = new LambdaQueryWrapper<Category>()
                .like(hasText(query.getCategoryName()), Category::getCategoryName, query.getCategoryName())
                .like(hasText(query.getCategoryCode()), Category::getCategoryCode, query.getCategoryCode())
                .eq(query.getStatus() != null, Category::getStatus, query.getStatus())
                .eq(query.getLevel() != null, Category::getLevel, query.getLevel())
                .eq(query.getParentId() != null, Category::getParentId, query.getParentId())
                .orderByAsc(Category::getLevel)
                .orderByAsc(Category::getParentId)
                .orderByAsc(Category::getSortNo)
                .orderByAsc(Category::getId);
        return categoryMapper.selectList(wrapper);
    }

    /* ==================== 私有辅助方法 ==================== */

    /** 仅把分类状态置为待审批，不动其他字段 */
    private void markPending(Long id) {
        Category pending = new Category();
        pending.setId(id);
        pending.setStatus(CategoryStatusEnum.PENDING.getCode());
        categoryMapper.updateById(pending);
    }

    /** 判断字符串是否有非空白文本 */
    private boolean hasText(String s) {
        return s != null && !s.trim().isEmpty();
    }

    /** 校验分类编码唯一，excludeId 为编辑时排除自身 */
    private void checkCodeUnique(String code, Long excludeId) {
        Long count = categoryMapper.selectCount(new LambdaQueryWrapper<Category>()
                .eq(Category::getCategoryCode, code)
                .ne(excludeId != null, Category::getId, excludeId));
        if (count != null && count > 0) {
            throw new BusinessException("分类编码已存在：" + code);
        }
    }

    /** 解析父级并返回新节点层级，同时校验层级上限 */
    private int resolveLevel(Long parentId) {
        if (TreeUtils.ROOT_PARENT_ID.equals(parentId)) {
            return 1;
        }
        Category parent = categoryMapper.selectById(parentId);
        if (parent == null) {
            throw new BusinessException("父级分类不存在，ID=" + parentId);
        }
        int level = parent.getLevel() + 1;
        if (level > MAX_LEVEL) {
            throw new BusinessException("分类层级超过最大限制 " + MAX_LEVEL + " 级");
        }
        return level;
    }

    /**
     * 判断 targetId 是否为 ancestorId 的子孙（沿 parentId 链向上查找）。
     * 用于移动分类时防止循环引用。
     */
    private boolean isDescendant(Long ancestorId, Long targetId) {
        Long current = targetId;
        int guard = 0;
        while (current != null && !TreeUtils.ROOT_PARENT_ID.equals(current) && guard++ < MAX_LEVEL + 5) {
            if (current.equals(ancestorId)) {
                return true;
            }
            Category node = categoryMapper.selectById(current);
            if (node == null) {
                return false;
            }
            current = node.getParentId();
        }
        return false;
    }

    /** 写一条待审批留痕，含前后值快照，申请人取自登录上下文 */
    private void writeAuditLog(Long categoryId, ChangeTypeEnum changeType,
                               Category before, Category after) {
        CategoryAuditLog log = new CategoryAuditLog();
        log.setCategoryId(categoryId);
        log.setChangeType(changeType.getCode());
        log.setApplicantId(UserContext.getUserId());
        log.setApplicantName(UserContext.getUserName());
        log.setAuditResult(AuditResultEnum.PENDING.getCode());
        log.setApplyTime(new Date());
        log.setCreateTime(new Date());

        ChangeSnapshot snapshot = new ChangeSnapshot();
        snapshot.setBefore(before);
        snapshot.setAfter(after);
        log.setChangeSnapshot(JsonUtils.toJson(snapshot));
        auditLogMapper.insert(log);
    }
}
