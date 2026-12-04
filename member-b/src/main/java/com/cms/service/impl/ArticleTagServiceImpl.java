package com.cms.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cms.common.context.UserContext;
import com.cms.common.exception.BusinessException;
import com.cms.dto.ArticleTagBindDTO;
import com.cms.dto.ArticleTagUnbindDTO;
import com.cms.entity.ArticleTag;
import com.cms.entity.Tag;
import com.cms.mapper.ArticleTagMapper;
import com.cms.mapper.TagMapper;
import com.cms.service.ArticleTagService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 文章-标签关联业务实现。
 *
 * <p>打标前校验标签存在且启用，已绑定关系幂等跳过；绑定/解绑在同一事务内
 * 维护关联表与标签 use_count。解绑为物理删除，use_count 不低于 0。
 * 文章存在性属成员A 域，由其接口与前端保证，此处不跨域校验。</p>
 */
@Service
public class ArticleTagServiceImpl implements ArticleTagService {

    /** 标签停用状态 */
    private static final int TAG_DISABLED = 0;

    private final ArticleTagMapper articleTagMapper;

    private final TagMapper tagMapper;

    public ArticleTagServiceImpl(ArticleTagMapper articleTagMapper, TagMapper tagMapper) {
        this.articleTagMapper = articleTagMapper;
        this.tagMapper = tagMapper;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void bind(ArticleTagBindDTO dto) {
        Long articleId = dto.getArticleId();
        for (Long tagId : dto.getTagIds()) {
            Tag tag = tagMapper.selectById(tagId);
            if (tag == null) {
                throw new BusinessException("标签不存在，ID=" + tagId);
            }
            if (tag.getStatus() != null && tag.getStatus() == TAG_DISABLED) {
                throw new BusinessException("标签已停用，不能打标：" + tag.getTagName());
            }
            // 联合唯一：已绑定则跳过，保证幂等且不重复计数
            Long exist = articleTagMapper.selectCount(new LambdaQueryWrapper<ArticleTag>()
                    .eq(ArticleTag::getArticleId, articleId)
                    .eq(ArticleTag::getTagId, tagId));
            if (exist != null && exist > 0) {
                continue;
            }

            ArticleTag relation = new ArticleTag();
            relation.setArticleId(articleId);
            relation.setTagId(tagId);
            relation.setBindBy(UserContext.getUserId());
            relation.setBindTime(new Date());
            articleTagMapper.insert(relation);

            Tag update = new Tag();
            update.setId(tagId);
            update.setUseCount((tag.getUseCount() == null ? 0 : tag.getUseCount()) + 1);
            tagMapper.updateById(update);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void unbind(ArticleTagUnbindDTO dto) {
        ArticleTag relation = articleTagMapper.selectOne(new LambdaQueryWrapper<ArticleTag>()
                .eq(ArticleTag::getArticleId, dto.getArticleId())
                .eq(ArticleTag::getTagId, dto.getTagId()));
        if (relation == null) {
            throw new BusinessException("该文章未绑定此标签，无法解绑");
        }
        // 物理删除（关联表无逻辑删除字段）
        articleTagMapper.deleteById(relation.getId());

        Tag tag = tagMapper.selectById(dto.getTagId());
        if (tag != null) {
            int current = tag.getUseCount() == null ? 0 : tag.getUseCount();
            Tag update = new Tag();
            update.setId(tag.getId());
            update.setUseCount(Math.max(0, current - 1));
            tagMapper.updateById(update);
        }
    }

    @Override
    public List<Tag> listTagsByArticle(Long articleId) {
        List<Long> tagIds = listTagIdsByArticle(articleId);
        if (tagIds.isEmpty()) {
            return new ArrayList<>();
        }
        return tagMapper.selectBatchIds(tagIds);
    }

    @Override
    public List<Long> listTagIdsByArticle(Long articleId) {
        List<ArticleTag> relations = articleTagMapper.selectList(new LambdaQueryWrapper<ArticleTag>()
                .eq(ArticleTag::getArticleId, articleId));
        List<Long> tagIds = new ArrayList<>(relations.size());
        for (ArticleTag relation : relations) {
            tagIds.add(relation.getTagId());
        }
        return tagIds;
    }

    @Override
    public Map<Long, List<Tag>> mapTagsByArticles(List<Long> articleIds) {
        Map<Long, List<Tag>> result = new HashMap<>();
        if (articleIds == null || articleIds.isEmpty()) {
            return result;
        }
        for (Long articleId : articleIds) {
            result.put(articleId, new ArrayList<>());
        }
        // 第一条 IN：一次取全部关联，替代逐篇查询
        List<ArticleTag> relations = articleTagMapper.selectList(new LambdaQueryWrapper<ArticleTag>()
                .in(ArticleTag::getArticleId, articleIds));
        if (relations.isEmpty()) {
            return result;
        }
        Set<Long> tagIds = new HashSet<>();
        for (ArticleTag relation : relations) {
            tagIds.add(relation.getTagId());
        }
        // 第二条 IN：一次取全部标签
        List<Tag> tags = tagMapper.selectBatchIds(tagIds);
        Map<Long, Tag> tagMap = new HashMap<>();
        for (Tag tag : tags) {
            tagMap.put(tag.getId(), tag);
        }
        for (ArticleTag relation : relations) {
            Tag tag = tagMap.get(relation.getTagId());
            if (tag != null) {
                result.get(relation.getArticleId()).add(tag);
            }
        }
        return result;
    }
}
