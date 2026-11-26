package com.cms.service;

import com.cms.common.exception.BusinessException;
import com.cms.dto.ArticleTagBindDTO;
import com.cms.dto.ArticleTagUnbindDTO;
import com.cms.entity.ArticleTag;
import com.cms.entity.Tag;
import com.cms.mapper.ArticleTagMapper;
import com.cms.mapper.TagMapper;
import com.cms.service.impl.ArticleTagServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ArticleTagServiceImpl 单元测试。
 *
 * <p>验证打标幂等、停用拦截、解绑计数联动、计数不为负及标签查询。</p>
 */
@ExtendWith(MockitoExtension.class)
class ArticleTagServiceImplTest {

    @Mock
    private ArticleTagMapper articleTagMapper;

    @Mock
    private TagMapper tagMapper;

    @InjectMocks
    private ArticleTagServiceImpl articleTagService;

    private Tag buildTag(Long id, int status, int useCount) {
        Tag tag = new Tag();
        tag.setId(id);
        tag.setTagName("T" + id);
        tag.setStatus(status);
        tag.setUseCount(useCount);
        return tag;
    }

    private ArticleTagBindDTO buildBindDTO(Long articleId, List<Long> tagIds) {
        ArticleTagBindDTO dto = new ArticleTagBindDTO();
        dto.setArticleId(articleId);
        dto.setTagIds(tagIds);
        return dto;
    }

    @Test
    void bind_newEnabledTag_shouldInsertAndIncrement() {
        when(tagMapper.selectById(1L)).thenReturn(buildTag(1L, 1, 3));
        when(articleTagMapper.selectCount(any())).thenReturn(0L);

        articleTagService.bind(buildBindDTO(100L, List.of(1L)));

        verify(articleTagMapper).insert(any(ArticleTag.class));
        ArgumentCaptor<Tag> captor = ArgumentCaptor.forClass(Tag.class);
        verify(tagMapper).updateById(captor.capture());
        assertEquals(4, captor.getValue().getUseCount());
    }

    @Test
    void bind_disabledTag_shouldThrow() {
        when(tagMapper.selectById(1L)).thenReturn(buildTag(1L, 0, 3));

        assertThrows(BusinessException.class,
                () -> articleTagService.bind(buildBindDTO(100L, List.of(1L))));
        verify(articleTagMapper, never()).insert(any());
    }

    @Test
    void bind_alreadyBound_shouldSkipIdempotent() {
        when(tagMapper.selectById(1L)).thenReturn(buildTag(1L, 1, 3));
        when(articleTagMapper.selectCount(any())).thenReturn(1L);

        articleTagService.bind(buildBindDTO(100L, List.of(1L)));

        verify(articleTagMapper, never()).insert(any());
        verify(tagMapper, never()).updateById(any());
    }

    @Test
    void bind_tagNotExist_shouldThrow() {
        when(tagMapper.selectById(9L)).thenReturn(null);

        assertThrows(BusinessException.class,
                () -> articleTagService.bind(buildBindDTO(100L, List.of(9L))));
    }

    @Test
    void unbind_existing_shouldDeleteAndDecrement() {
        ArticleTag relation = new ArticleTag();
        relation.setId(50L);
        relation.setArticleId(100L);
        relation.setTagId(1L);
        when(articleTagMapper.selectOne(any())).thenReturn(relation);
        when(tagMapper.selectById(1L)).thenReturn(buildTag(1L, 1, 4));

        ArticleTagUnbindDTO dto = new ArticleTagUnbindDTO();
        dto.setArticleId(100L);
        dto.setTagId(1L);
        articleTagService.unbind(dto);

        verify(articleTagMapper).deleteById(50L);
        ArgumentCaptor<Tag> captor = ArgumentCaptor.forClass(Tag.class);
        verify(tagMapper).updateById(captor.capture());
        assertEquals(3, captor.getValue().getUseCount());
    }

    @Test
    void unbind_notBound_shouldThrow() {
        when(articleTagMapper.selectOne(any())).thenReturn(null);

        ArticleTagUnbindDTO dto = new ArticleTagUnbindDTO();
        dto.setArticleId(100L);
        dto.setTagId(1L);
        assertThrows(BusinessException.class, () -> articleTagService.unbind(dto));
        verify(articleTagMapper, never()).deleteById(any());
    }

    @Test
    void unbind_useCountZero_shouldNotGoNegative() {
        ArticleTag relation = new ArticleTag();
        relation.setId(50L);
        relation.setTagId(1L);
        when(articleTagMapper.selectOne(any())).thenReturn(relation);
        when(tagMapper.selectById(1L)).thenReturn(buildTag(1L, 1, 0));

        ArticleTagUnbindDTO dto = new ArticleTagUnbindDTO();
        dto.setArticleId(100L);
        dto.setTagId(1L);
        articleTagService.unbind(dto);

        ArgumentCaptor<Tag> captor = ArgumentCaptor.forClass(Tag.class);
        verify(tagMapper).updateById(captor.capture());
        assertEquals(0, captor.getValue().getUseCount());
    }

    @Test
    void listTagsByArticle_shouldReturnTags() {
        ArticleTag r1 = new ArticleTag();
        r1.setTagId(1L);
        ArticleTag r2 = new ArticleTag();
        r2.setTagId(2L);
        when(articleTagMapper.selectList(any())).thenReturn(Arrays.asList(r1, r2));
        when(tagMapper.selectBatchIds(any())).thenReturn(
                Arrays.asList(buildTag(1L, 1, 0), buildTag(2L, 1, 0)));

        List<Tag> tags = articleTagService.listTagsByArticle(100L);

        assertEquals(2, tags.size());
    }

    @Test
    void listTagsByArticle_empty_shouldReturnEmpty() {
        when(articleTagMapper.selectList(any())).thenReturn(Collections.emptyList());

        List<Tag> tags = articleTagService.listTagsByArticle(100L);

        assertTrue(tags.isEmpty());
        verify(tagMapper, never()).selectBatchIds(any());
    }

    /* ==================== B-09：N+1 批量分组 ==================== */

    @Test
    void mapTagsByArticles_shouldGroupWithTwoInQueries() {
        when(articleTagMapper.selectList(any())).thenReturn(Arrays.asList(
                buildRelation(100L, 1L), buildRelation(100L, 2L), buildRelation(200L, 2L)));
        when(tagMapper.selectBatchIds(any())).thenReturn(
                Arrays.asList(buildTag(1L, 1, 0), buildTag(2L, 1, 0)));

        Map<Long, List<Tag>> map = articleTagService.mapTagsByArticles(Arrays.asList(100L, 200L));

        assertEquals(2, map.get(100L).size());
        assertEquals(1, map.get(200L).size());
        // 固定两条查询，无逐篇查询
        verify(articleTagMapper, times(1)).selectList(any());
        verify(tagMapper, times(1)).selectBatchIds(any());
    }

    @Test
    void mapTagsByArticles_noRelations_shouldKeepEmptyLists() {
        when(articleTagMapper.selectList(any())).thenReturn(Collections.emptyList());

        Map<Long, List<Tag>> map = articleTagService.mapTagsByArticles(List.of(100L, 200L));

        assertEquals(2, map.size());
        assertTrue(map.get(100L).isEmpty());
        assertTrue(map.get(200L).isEmpty());
        verify(tagMapper, never()).selectBatchIds(any());
    }

    @Test
    void mapTagsByArticles_emptyInput_shouldReturnEmptyMap() {
        Map<Long, List<Tag>> map = articleTagService.mapTagsByArticles(Collections.emptyList());

        assertTrue(map.isEmpty());
        verify(articleTagMapper, never()).selectList(any());
    }

    private ArticleTag buildRelation(Long articleId, Long tagId) {
        ArticleTag r = new ArticleTag();
        r.setArticleId(articleId);
        r.setTagId(tagId);
        return r;
    }
}
