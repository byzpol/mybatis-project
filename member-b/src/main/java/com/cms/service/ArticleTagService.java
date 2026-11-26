package com.cms.service;

import com.cms.dto.ArticleTagBindDTO;
import com.cms.dto.ArticleTagUnbindDTO;
import com.cms.entity.Tag;

import java.util.List;
import java.util.Map;

/**
 * 文章-标签关联业务接口（绑定/解绑/查询）。
 */
public interface ArticleTagService {

    /** 批量打标：校验标签存在且启用，幂等绑定并联动 use_count */
    void bind(ArticleTagBindDTO dto);

    /** 解绑单个标签：物理删除关系并联动 use_count */
    void unbind(ArticleTagUnbindDTO dto);

    /** 查询文章已绑定的标签列表 */
    List<Tag> listTagsByArticle(Long articleId);

    /** 查询文章已绑定的标签ID集合 */
    List<Long> listTagIdsByArticle(Long articleId);

    /**
     * 批量查询多篇文章的标签并按文章ID分组（N+1 治理）。
     * 固定两条 IN 查询，避免逐篇查询；每篇文章均有 key，无标签时值为空列表。
     */
    Map<Long, List<Tag>> mapTagsByArticles(List<Long> articleIds);
}
