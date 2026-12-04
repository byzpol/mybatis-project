package com.cms.service;

import com.cms.common.exception.BusinessException;
import com.cms.dto.TagSaveDTO;
import com.cms.dto.TagStatusDTO;
import com.cms.entity.Tag;
import com.cms.mapper.ArticleTagMapper;
import com.cms.mapper.TagMapper;
import com.cms.service.impl.TagServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * TagServiceImpl 单元测试。
 *
 * <p>验证标签新增默认值、名称唯一、启停合法性、删除占用校验等逻辑。</p>
 */
@ExtendWith(MockitoExtension.class)
class TagServiceImplTest {

    @Mock
    private TagMapper tagMapper;

    @Mock
    private ArticleTagMapper articleTagMapper;

    @InjectMocks
    private TagServiceImpl tagService;

    private Tag buildTag(Long id) {
        Tag tag = new Tag();
        tag.setId(id);
        tag.setTagName("Java");
        tag.setUseCount(3);
        tag.setStatus(1);
        return tag;
    }

    private TagSaveDTO buildSaveDTO(Long id, String name) {
        TagSaveDTO dto = new TagSaveDTO();
        dto.setId(id);
        dto.setTagName(name);
        dto.setDescription("desc");
        return dto;
    }

    @Test
    void create_valid_shouldInsertWithUseCount0AndEnabled() {
        when(tagMapper.selectCount(any())).thenReturn(0L);

        tagService.create(buildSaveDTO(null, "Java"));

        ArgumentCaptor<Tag> captor = ArgumentCaptor.forClass(Tag.class);
        verify(tagMapper).insert(captor.capture());
        assertEquals(0, captor.getValue().getUseCount());
        assertEquals(1, captor.getValue().getStatus());
    }

    @Test
    void create_duplicateName_shouldThrow() {
        when(tagMapper.selectCount(any())).thenReturn(1L);

        assertThrows(BusinessException.class,
                () -> tagService.create(buildSaveDTO(null, "Java")));
        verify(tagMapper, never()).insert(any());
    }

    @Test
    void update_valid_shouldUpdate() {
        when(tagMapper.selectById(1L)).thenReturn(buildTag(1L));
        when(tagMapper.selectCount(any())).thenReturn(0L);

        tagService.update(buildSaveDTO(1L, "Java"));

        verify(tagMapper).updateById(any(Tag.class));
    }

    @Test
    void update_notExist_shouldThrow() {
        when(tagMapper.selectById(99L)).thenReturn(null);

        assertThrows(BusinessException.class,
                () -> tagService.update(buildSaveDTO(99L, "Java")));
    }

    @Test
    void changeStatus_valid_shouldUpdate() {
        when(tagMapper.selectById(1L)).thenReturn(buildTag(1L));

        TagStatusDTO dto = new TagStatusDTO();
        dto.setId(1L);
        dto.setStatus(0);
        tagService.changeStatus(dto);

        ArgumentCaptor<Tag> captor = ArgumentCaptor.forClass(Tag.class);
        verify(tagMapper).updateById(captor.capture());
        assertEquals(0, captor.getValue().getStatus());
    }

    @Test
    void changeStatus_invalidStatus_shouldThrow() {
        when(tagMapper.selectById(1L)).thenReturn(buildTag(1L));

        TagStatusDTO dto = new TagStatusDTO();
        dto.setId(1L);
        dto.setStatus(5);
        assertThrows(BusinessException.class, () -> tagService.changeStatus(dto));
    }

    @Test
    void remove_inUse_shouldThrow() {
        when(tagMapper.selectById(1L)).thenReturn(buildTag(1L));
        when(articleTagMapper.selectCount(any())).thenReturn(2L);

        assertThrows(BusinessException.class, () -> tagService.remove(1L));
        verify(tagMapper, never()).deleteById(any());
    }

    @Test
    void remove_notInUse_shouldDelete() {
        when(tagMapper.selectById(1L)).thenReturn(buildTag(1L));
        when(articleTagMapper.selectCount(any())).thenReturn(0L);

        tagService.remove(1L);

        verify(tagMapper).deleteById(1L);
    }

    @Test
    void remove_notExist_shouldThrow() {
        when(tagMapper.selectById(99L)).thenReturn(null);

        assertThrows(BusinessException.class, () -> tagService.remove(99L));
    }
}
