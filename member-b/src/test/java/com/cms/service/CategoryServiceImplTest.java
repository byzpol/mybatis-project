package com.cms.service;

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
import com.cms.enums.CategoryStatusEnum;
import com.cms.mapper.CategoryAuditLogMapper;
import com.cms.mapper.CategoryMapper;
import com.cms.service.impl.CategoryServiceImpl;
import com.cms.util.JsonUtils;
import com.cms.vo.CategoryTreeVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * CategoryServiceImpl 单元测试（先审后改）。
 *
 * <p>验证提交阶段的层级计算、防环、编码唯一、待审批状态与快照写入，
 * 并确认提交时不会直接让变更生效。</p>
 */
@ExtendWith(MockitoExtension.class)
class CategoryServiceImplTest {

    @Mock
    private CategoryMapper categoryMapper;

    @Mock
    private CategoryAuditLogMapper auditLogMapper;

    @InjectMocks
    private CategoryServiceImpl categoryService;

    @BeforeEach
    void setUp() {
        UserContext.set(100L, "测试管理员");
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private Category buildCategory(Long id, Long parentId, int level) {
        Category c = new Category();
        c.setId(id);
        c.setParentId(parentId);
        c.setLevel(level);
        c.setIsLeaf(1);
        c.setStatus(CategoryStatusEnum.ENABLED.getCode());
        return c;
    }

    private CategorySaveDTO buildSaveDTO(Long id, Long parentId, String code) {
        CategorySaveDTO dto = new CategorySaveDTO();
        dto.setId(id);
        dto.setParentId(parentId);
        dto.setCategoryCode(code);
        dto.setCategoryName("测试分类");
        dto.setSortNo(1);
        return dto;
    }

    /** 捕获并解析审批记录中的快照 */
    private ChangeSnapshot captureSnapshot() {
        ArgumentCaptor<CategoryAuditLog> logCaptor = ArgumentCaptor.forClass(CategoryAuditLog.class);
        verify(auditLogMapper).insert(logCaptor.capture());
        CategoryAuditLog log = logCaptor.getValue();
        assertEquals(AuditResultEnum.PENDING.getCode(), log.getAuditResult());
        return JsonUtils.fromJson(log.getChangeSnapshot(), ChangeSnapshot.class);
    }

    /* ==================== 新增 ==================== */

    @Test
    void create_root_shouldBeLevel1LeafAndPending() {
        when(categoryMapper.selectCount(any())).thenReturn(0L);

        categoryService.create(buildSaveDTO(null, 0L, "ROOT"));

        ArgumentCaptor<Category> captor = ArgumentCaptor.forClass(Category.class);
        verify(categoryMapper).insert(captor.capture());
        Category saved = captor.getValue();
        assertEquals(1, saved.getLevel());
        assertEquals(1, saved.getIsLeaf());
        assertEquals(CategoryStatusEnum.PENDING.getCode(), saved.getStatus());

        ChangeSnapshot snapshot = captureSnapshot();
        assertNull(snapshot.getBefore());
        assertNotNull(snapshot.getAfter());
        assertEquals(1, snapshot.getAfter().getLevel());
    }

    @Test
    void create_child_shouldInheritLevelButNotTouchParentLeaf() {
        when(categoryMapper.selectCount(any())).thenReturn(0L);
        when(categoryMapper.selectById(10L)).thenReturn(buildCategory(10L, 0L, 2));

        categoryService.create(buildSaveDTO(null, 10L, "CHILD"));

        ArgumentCaptor<Category> captor = ArgumentCaptor.forClass(Category.class);
        verify(categoryMapper).insert(captor.capture());
        assertEquals(3, captor.getValue().getLevel());
        // 提交阶段不更新父级 isLeaf，待审批通过才处理
        verify(categoryMapper, never()).updateById(any());

        ChangeSnapshot snapshot = captureSnapshot();
        assertEquals(3, snapshot.getAfter().getLevel());
    }

    @Test
    void create_duplicateCode_shouldThrow() {
        when(categoryMapper.selectCount(any())).thenReturn(1L);

        assertThrows(BusinessException.class,
                () -> categoryService.create(buildSaveDTO(null, 0L, "DUP")));
        verify(categoryMapper, never()).insert(any());
        verify(auditLogMapper, never()).insert(any());
    }

    @Test
    void create_exceedMaxLevel_shouldThrow() {
        when(categoryMapper.selectCount(any())).thenReturn(0L);
        when(categoryMapper.selectById(10L)).thenReturn(buildCategory(10L, 9L, 5));

        assertThrows(BusinessException.class,
                () -> categoryService.create(buildSaveDTO(null, 10L, "DEEP")));
        verify(categoryMapper, never()).insert(any());
    }

    @Test
    void create_parentNotExist_shouldThrow() {
        when(categoryMapper.selectCount(any())).thenReturn(0L);
        when(categoryMapper.selectById(99L)).thenReturn(null);

        assertThrows(BusinessException.class,
                () -> categoryService.create(buildSaveDTO(null, 99L, "X")));
    }

    /* ==================== 编辑 / 防环 ==================== */

    @Test
    void update_moveToSelf_shouldThrow() {
        when(categoryMapper.selectById(1L)).thenReturn(buildCategory(1L, 0L, 1));
        when(categoryMapper.selectCount(any())).thenReturn(0L);

        assertThrows(BusinessException.class,
                () -> categoryService.update(buildSaveDTO(1L, 1L, "MOVE")));
    }

    @Test
    void update_moveToDescendant_shouldThrow() {
        when(categoryMapper.selectById(1L)).thenReturn(buildCategory(1L, 0L, 1));
        when(categoryMapper.selectCount(any())).thenReturn(0L);
        // 节点3 的父是1，即3是1的子孙
        when(categoryMapper.selectById(3L)).thenReturn(buildCategory(3L, 1L, 2));

        assertThrows(BusinessException.class,
                () -> categoryService.update(buildSaveDTO(1L, 3L, "MOVE")));
    }

    @Test
    void update_normalMove_shouldOnlyMarkPendingAndKeepSnapshot() {
        when(categoryMapper.selectById(1L)).thenReturn(buildCategory(1L, 0L, 1));
        when(categoryMapper.selectCount(any())).thenReturn(0L);
        when(categoryMapper.selectById(20L)).thenReturn(buildCategory(20L, 0L, 2));

        categoryService.update(buildSaveDTO(1L, 20L, "MOVE"));

        // 当前库内只置待审批，不应用新字段
        ArgumentCaptor<Category> pendingCaptor = ArgumentCaptor.forClass(Category.class);
        verify(categoryMapper).updateById(pendingCaptor.capture());
        assertEquals(CategoryStatusEnum.PENDING.getCode(), pendingCaptor.getValue().getStatus());

        ChangeSnapshot snapshot = captureSnapshot();
        assertEquals(1, snapshot.getBefore().getLevel());
        assertEquals(3, snapshot.getAfter().getLevel());
        assertEquals(20L, snapshot.getAfter().getParentId());
    }

    /* ==================== 删除 ==================== */

    @Test
    void remove_withChildren_shouldThrow() {
        when(categoryMapper.selectById(1L)).thenReturn(buildCategory(1L, 0L, 1));
        when(categoryMapper.selectCount(any())).thenReturn(2L);

        assertThrows(BusinessException.class, () -> categoryService.remove(1L));
        verify(categoryMapper, never()).deleteById(any(Long.class));
    }

    @Test
    void remove_leaf_shouldOnlyMarkPendingNotDelete() {
        when(categoryMapper.selectById(5L)).thenReturn(buildCategory(5L, 2L, 2));
        when(categoryMapper.selectCount(any())).thenReturn(0L);

        categoryService.remove(5L);

        // 提交阶段不删除
        verify(categoryMapper, never()).deleteById(any());
        ArgumentCaptor<Category> pendingCaptor = ArgumentCaptor.forClass(Category.class);
        verify(categoryMapper).updateById(pendingCaptor.capture());
        assertEquals(CategoryStatusEnum.PENDING.getCode(), pendingCaptor.getValue().getStatus());

        ChangeSnapshot snapshot = captureSnapshot();
        assertNotNull(snapshot.getBefore());
        assertNull(snapshot.getAfter());
    }

    /* ==================== 批量排序 ==================== */

    @Test
    void batchSort_valid_shouldUpdateEach() {
        when(categoryMapper.selectById(1L)).thenReturn(buildCategory(1L, 0L, 1));
        when(categoryMapper.selectById(2L)).thenReturn(buildCategory(2L, 0L, 1));

        List<CategorySortItem> items = Arrays.asList(buildSortItem(1L, 9), buildSortItem(2L, 8));
        categoryService.batchUpdateSort(items);

        verify(categoryMapper, times(2)).updateById(any(Category.class));
    }

    @Test
    void batchSort_idNotExist_shouldThrow() {
        when(categoryMapper.selectById(99L)).thenReturn(null);

        assertThrows(BusinessException.class,
                () -> categoryService.batchUpdateSort(List.of(buildSortItem(99L, 1))));
    }

    private CategorySortItem buildSortItem(Long id, int sortNo) {
        CategorySortItem item = new CategorySortItem();
        item.setId(id);
        item.setSortNo(sortNo);
        return item;
    }

    /* ==================== 启停提交 ==================== */

    @Test
    void submitStatus_invalidType_shouldThrow() {
        when(categoryMapper.selectById(1L)).thenReturn(buildCategory(1L, 0L, 1));

        CategoryStatusDTO dto = new CategoryStatusDTO();
        dto.setId(1L);
        dto.setChangeType(1); // 新增，非启停
        assertThrows(BusinessException.class, () -> categoryService.submitStatusChange(dto));
    }

    @Test
    void submitStatus_enable_shouldMarkPendingWithTargetSnapshot() {
        when(categoryMapper.selectById(1L)).thenReturn(buildCategory(1L, 0L, 1));

        CategoryStatusDTO dto = new CategoryStatusDTO();
        dto.setId(1L);
        dto.setChangeType(3); // 启用
        categoryService.submitStatusChange(dto);

        verify(categoryMapper).updateById(any(Category.class));
        ChangeSnapshot snapshot = captureSnapshot();
        assertEquals(CategoryStatusEnum.ENABLED.getCode(), snapshot.getAfter().getStatus());
        assertEquals(CategoryStatusEnum.ENABLED.getCode(), snapshot.getBefore().getStatus());
    }

    /* ==================== B-09：懒加载/子树/多维筛选 ==================== */

    @Test
    void listChildren_shouldQueryByParent() {
        when(categoryMapper.selectList(any())).thenReturn(List.of(buildCategory(3L, 1L, 2)));

        List<Category> children = categoryService.listChildren(1L);

        assertEquals(1, children.size());
        assertEquals(3L, children.get(0).getId());
    }

    @Test
    void subtree_shouldOnlyKeepRootAndDescendants() {
        Category c1 = buildCategory(1L, 0L, 1);
        Category c2 = buildCategory(2L, 0L, 1);
        Category c3 = buildCategory(3L, 1L, 2);
        Category c5 = buildCategory(5L, 3L, 3);
        when(categoryMapper.selectById(1L)).thenReturn(c1);
        when(categoryMapper.selectList(any())).thenReturn(Arrays.asList(c1, c2, c3, c5));

        List<CategoryTreeVO> tree = categoryService.subtree(1L);

        // 仅含根1及其子孙，不含另一棵根2
        assertEquals(1, tree.size());
        assertEquals(1L, tree.get(0).getId());
        assertEquals(1, tree.get(0).getChildren().size());
        assertEquals(3L, tree.get(0).getChildren().get(0).getId());
    }

    @Test
    void subtree_rootNotExist_shouldReturnEmpty() {
        when(categoryMapper.selectById(99L)).thenReturn(null);

        assertTrue(categoryService.subtree(99L).isEmpty());
    }

    @Test
    void search_shouldReturnFilteredList() {
        CategoryQueryDTO query = new CategoryQueryDTO();
        query.setStatus(2);
        query.setCategoryName("技术");
        when(categoryMapper.selectList(any())).thenReturn(List.of(buildCategory(1L, 0L, 1)));

        List<Category> result = categoryService.search(query);

        assertEquals(1, result.size());
    }

    /* ==================== B-10：边界异常补充 ==================== */

    @Test
    void update_withNullId_shouldThrow() {
        assertThrows(BusinessException.class,
                () -> categoryService.update(buildSaveDTO(null, 0L, "X")));
        verify(categoryMapper, never()).updateById(any());
    }

    @Test
    void batchSort_empty_shouldThrow() {
        assertThrows(BusinessException.class,
                () -> categoryService.batchUpdateSort(List.of()));
        verify(categoryMapper, never()).updateById(any());
    }
}
