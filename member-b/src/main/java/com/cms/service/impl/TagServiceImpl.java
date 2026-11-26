package com.cms.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.cms.common.exception.BusinessException;
import com.cms.dto.TagSaveDTO;
import com.cms.dto.TagStatusDTO;
import com.cms.entity.ArticleTag;
import com.cms.entity.Tag;
import com.cms.mapper.ArticleTagMapper;
import com.cms.mapper.TagMapper;
import com.cms.service.TagService;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 标签库业务实现。
 *
 * <p>标签名称唯一，新增初始使用次数 0、默认启用；删除前做文章占用校验，
 * 防止删掉仍被引用的标签。use_count 的增减由 B-08 绑定/解绑维护。</p>
 */
@Service
public class TagServiceImpl implements TagService {

    /** 标签启用状态 */
    private static final int TAG_ENABLED = 1;

    /** 标签停用状态 */
    private static final int TAG_DISABLED = 0;

    private final TagMapper tagMapper;

    private final ArticleTagMapper articleTagMapper;

    public TagServiceImpl(TagMapper tagMapper, ArticleTagMapper articleTagMapper) {
        this.tagMapper = tagMapper;
        this.articleTagMapper = articleTagMapper;
    }

    @Override
    public IPage<Tag> page(int page, int size, String tagName, Integer status) {
        Page<Tag> p = new Page<>(page, size);
        LambdaQueryWrapper<Tag> wrapper = new LambdaQueryWrapper<Tag>()
                .like(tagName != null && !tagName.trim().isEmpty(), Tag::getTagName, tagName)
                .eq(status != null, Tag::getStatus, status)
                .orderByDesc(Tag::getUseCount)
                .orderByAsc(Tag::getId);
        return tagMapper.selectPage(p, wrapper);
    }

    @Override
    public Tag getById(Long id) {
        return tagMapper.selectById(id);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void create(TagSaveDTO dto) {
        checkNameUnique(dto.getTagName(), null);

        Tag tag = new Tag();
        BeanUtils.copyProperties(dto, tag);
        tag.setId(null);
        tag.setUseCount(0);
        tag.setStatus(TAG_ENABLED);
        tagMapper.insert(tag);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void update(TagSaveDTO dto) {
        if (dto.getId() == null) {
            throw new BusinessException("编辑标签时ID不能为空");
        }
        if (tagMapper.selectById(dto.getId()) == null) {
            throw new BusinessException("标签不存在或已被删除");
        }
        checkNameUnique(dto.getTagName(), dto.getId());

        Tag tag = new Tag();
        BeanUtils.copyProperties(dto, tag);
        // useCount、status 为 null，MP 默认不更新，原值保留
        tagMapper.updateById(tag);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void changeStatus(TagStatusDTO dto) {
        if (tagMapper.selectById(dto.getId()) == null) {
            throw new BusinessException("标签不存在或已被删除");
        }
        if (dto.getStatus() != TAG_ENABLED && dto.getStatus() != TAG_DISABLED) {
            throw new BusinessException("标签状态只能是0停用或1启用");
        }
        Tag update = new Tag();
        update.setId(dto.getId());
        update.setStatus(dto.getStatus());
        tagMapper.updateById(update);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void remove(Long id) {
        if (tagMapper.selectById(id) == null) {
            throw new BusinessException("标签不存在或已被删除");
        }
        // 占用校验：存在文章绑定关系时拒绝删除
        Long refCount = articleTagMapper.selectCount(new LambdaQueryWrapper<ArticleTag>()
                .eq(ArticleTag::getTagId, id));
        if (refCount != null && refCount > 0) {
            throw new BusinessException("该标签已被文章使用，不能删除，可改为停用");
        }
        tagMapper.deleteById(id);
    }

    /* ==================== 私有辅助方法 ==================== */

    /** 校验标签名称唯一，excludeId 为编辑时排除自身 */
    private void checkNameUnique(String name, Long excludeId) {
        Long count = tagMapper.selectCount(new LambdaQueryWrapper<Tag>()
                .eq(Tag::getTagName, name)
                .ne(excludeId != null, Tag::getId, excludeId));
        if (count != null && count > 0) {
            throw new BusinessException("标签名称已存在：" + name);
        }
    }
}
