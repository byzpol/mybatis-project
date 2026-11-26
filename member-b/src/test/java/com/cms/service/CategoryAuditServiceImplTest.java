package com.cms.service;

import com.cms.common.context.UserContext;
import com.cms.common.exception.BusinessException;
import com.cms.dto.ChangeSnapshot;
import com.cms.entity.Category;
import com.cms.entity.CategoryAuditLog;
import com.cms.enums.AuditResultEnum;
import com.cms.enums.CategoryStatusEnum;
import com.cms.mapper.CategoryAuditLogMapper;
import com.cms.mapper.CategoryMapper;
import com.cms.service.impl.CategoryAuditServiceImpl;
import com.cms.util.JsonUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * CategoryAuditServiceImpl 单元测试。
 *
 * <p>验证五种变更类型在通过/驳回时的状态流转、快照执行与恢复、
 * 留痕回写，以及重复审批、记录缺失等异常分支。</p>
 */
@ExtendWith(MockitoExtension.class)
class CategoryAuditServiceImplTest {

    @Mock
    private CategoryMapper categoryMapper;

    @Mock
    private CategoryAuditLogMapper auditLogMapper;

    @InjectMocks
    private CategoryAuditServiceImpl auditService;

    @BeforeEach
    void setUp() {
        UserContext.set(100L, "审批管理员");
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private Category buildCategory(Long id, Long parentId, int status) {
        Category c = new Category();
        c.setId(id);
        c.setParentId(parentId);
        c.setLevel(1);
        c.setIsLeaf(1);
        c.setStatus(status);
        return c;
    }

    private CategoryAuditLog buildPendingLog(Long logId, Long categoryId, int changeType) {
        CategoryAuditLog log = new CategoryAuditLog();
        log.setId(logId);
        log.setCategoryId(categoryId);
        log.setChangeType(changeType);
        log.setAuditResult(AuditResultEnum.PENDING.getCode());
        log.setApplyTime(new Date());
        return log;
    }

    private String snapshotJson(Category before, Category after) {
        ChangeSnapshot s = new ChangeSnapshot();
        s.setBefore(before);
        s.setAfter(after);
        return JsonUtils.toJson(s);
    }

    /* ==================== 通过 ==================== */

    @Test
    void approve_create_shouldEnable() {
        Category category = buildCategory(10L, 0L, CategoryStatusEnum.PENDING.getCode());
        CategoryAuditLog log = buildPendingLog(1L, 10L, 1);
        log.setChangeSnapshot(snapshotJson(null, category));
        when(auditLogMapper.selectById(1L)).thenReturn(log);
        when(categoryMapper.selectById(10L)).thenReturn(category);

        auditService.approve(1L, "同意");

        ArgumentCaptor<Category> catCaptor = ArgumentCaptor.forClass(Category.class);
        verify(categoryMapper).updateById(catCaptor.capture());
        assertEquals(CategoryStatusEnum.ENABLED.getCode(), catCaptor.getValue().getStatus());
        assertFinished(log, AuditResultEnum.APPROVED);
    }

    @Test
    void approve_update_shouldApplyAfter() {
        Category current = buildCategory(10L, 0L, CategoryStatusEnum.PENDING.getCode());
        Category after = buildCategory(10L, 20L, CategoryStatusEnum.PENDING.getCode());
        after.setLevel(3);
        after.setCategoryName("新名称");
        CategoryAuditLog log = buildPendingLog(1L, 10L, 2);
        log.setChangeSnapshot(snapshotJson(current, after));
        when(auditLogMapper.selectById(1L)).thenReturn(log);
        when(categoryMapper.selectById(10L)).thenReturn(current);

        auditService.approve(1L, "同意修改");

        ArgumentCaptor<Category> catCaptor = ArgumentCaptor.forClass(Category.class);
        verify(categoryMapper).updateById(catCaptor.capture());
        Category applied = catCaptor.getValue();
        assertEquals(20L, applied.getParentId());
        assertEquals(3, applied.getLevel());
        assertEquals(CategoryStatusEnum.ENABLED.getCode(), applied.getStatus());
    }

    @Test
    void approve_delete_shouldDeleteAndRestoreParentLeaf() {
        Category category = buildCategory(10L, 2L, CategoryStatusEnum.PENDING.getCode());
        CategoryAuditLog log = buildPendingLog(1L, 10L, 5);
        log.setChangeSnapshot(snapshotJson(category, null));
        when(auditLogMapper.selectById(1L)).thenReturn(log);
        when(categoryMapper.selectById(10L)).thenReturn(category);
        when(categoryMapper.selectCount(any())).thenReturn(0L);

        auditService.approve(1L, "同意删除");

        verify(categoryMapper).deleteById(10L);
        ArgumentCaptor<Category> leafCaptor = ArgumentCaptor.forClass(Category.class);
        verify(categoryMapper).updateById(leafCaptor.capture());
        assertEquals(2L, leafCaptor.getValue().getId());
        assertEquals(1, leafCaptor.getValue().getIsLeaf());
    }

    @Test
    void approve_enable_shouldEnable() {
        Category category = buildCategory(10L, 0L, CategoryStatusEnum.PENDING.getCode());
        Category after = buildCategory(10L, 0L, CategoryStatusEnum.ENABLED.getCode());
        CategoryAuditLog log = buildPendingLog(1L, 10L, 3);
        log.setChangeSnapshot(snapshotJson(category, after));
        when(auditLogMapper.selectById(1L)).thenReturn(log);
        when(categoryMapper.selectById(10L)).thenReturn(category);

        auditService.approve(1L, null);

        ArgumentCaptor<Category> catCaptor = ArgumentCaptor.forClass(Category.class);
        verify(categoryMapper).updateById(catCaptor.capture());
        assertEquals(CategoryStatusEnum.ENABLED.getCode(), catCaptor.getValue().getStatus());
    }

    @Test
    void approve_disable_shouldDisable() {
        Category category = buildCategory(10L, 0L, CategoryStatusEnum.PENDING.getCode());
        Category after = buildCategory(10L, 0L, CategoryStatusEnum.DISABLED.getCode());
        CategoryAuditLog log = buildPendingLog(1L, 10L, 4);
        log.setChangeSnapshot(snapshotJson(category, after));
        when(auditLogMapper.selectById(1L)).thenReturn(log);
        when(categoryMapper.selectById(10L)).thenReturn(category);

        auditService.approve(1L, "停用");

        ArgumentCaptor<Category> catCaptor = ArgumentCaptor.forClass(Category.class);
        verify(categoryMapper).updateById(catCaptor.capture());
        assertEquals(CategoryStatusEnum.DISABLED.getCode(), catCaptor.getValue().getStatus());
    }

    /* ==================== 驳回 ==================== */

    @Test
    void reject_withoutOpinion_shouldThrow() {
        assertThrows(BusinessException.class, () -> auditService.reject(1L, "  "));
        verify(auditLogMapper, never()).selectById(any());
    }

    @Test
    void reject_create_shouldDeletePlaceholder() {
        Category category = buildCategory(10L, 0L, CategoryStatusEnum.PENDING.getCode());
        CategoryAuditLog log = buildPendingLog(1L, 10L, 1);
        log.setChangeSnapshot(snapshotJson(null, category));
        when(auditLogMapper.selectById(1L)).thenReturn(log);
        when(categoryMapper.selectById(10L)).thenReturn(category);

        auditService.reject(1L, "资料不全");

        verify(categoryMapper).deleteById(10L);
        assertFinished(log, AuditResultEnum.REJECTED);
    }

    @Test
    void reject_update_shouldMarkRejected() {
        Category current = buildCategory(10L, 0L, CategoryStatusEnum.PENDING.getCode());
        Category after = buildCategory(10L, 20L, CategoryStatusEnum.PENDING.getCode());
        CategoryAuditLog log = buildPendingLog(1L, 10L, 2);
        log.setChangeSnapshot(snapshotJson(current, after));
        when(auditLogMapper.selectById(1L)).thenReturn(log);
        when(categoryMapper.selectById(10L)).thenReturn(current);

        auditService.reject(1L, "不允许修改");

        ArgumentCaptor<Category> catCaptor = ArgumentCaptor.forClass(Category.class);
        verify(categoryMapper).updateById(catCaptor.capture());
        assertEquals(CategoryStatusEnum.REJECTED.getCode(), catCaptor.getValue().getStatus());
        verify(categoryMapper, never()).deleteById(any());
    }

    @Test
    void reject_enable_shouldRestoreOriginStatus() {
        Category current = buildCategory(10L, 0L, CategoryStatusEnum.PENDING.getCode());
        Category before = buildCategory(10L, 0L, CategoryStatusEnum.DISABLED.getCode());
        Category after = buildCategory(10L, 0L, CategoryStatusEnum.ENABLED.getCode());
        CategoryAuditLog log = buildPendingLog(1L, 10L, 3);
        log.setChangeSnapshot(snapshotJson(before, after));
        when(auditLogMapper.selectById(1L)).thenReturn(log);
        when(categoryMapper.selectById(10L)).thenReturn(current);

        auditService.reject(1L, "暂不启用");

        ArgumentCaptor<Category> catCaptor = ArgumentCaptor.forClass(Category.class);
        verify(categoryMapper).updateById(catCaptor.capture());
        // 恢复为申请前的停用状态
        assertEquals(CategoryStatusEnum.DISABLED.getCode(), catCaptor.getValue().getStatus());
    }

    /* ==================== 异常分支 ==================== */

    @Test
    void approve_alreadyHandled_shouldThrow() {
        CategoryAuditLog log = buildPendingLog(1L, 10L, 1);
        log.setAuditResult(AuditResultEnum.APPROVED.getCode());
        when(auditLogMapper.selectById(1L)).thenReturn(log);

        assertThrows(BusinessException.class, () -> auditService.approve(1L, "x"));
        verify(categoryMapper, never()).updateById(any());
    }

    @Test
    void approve_logNotExist_shouldThrow() {
        when(auditLogMapper.selectById(99L)).thenReturn(null);

        assertThrows(BusinessException.class, () -> auditService.approve(99L, "x"));
    }

    private void assertFinished(CategoryAuditLog log, AuditResultEnum result) {
        ArgumentCaptor<CategoryAuditLog> logCaptor = ArgumentCaptor.forClass(CategoryAuditLog.class);
        verify(auditLogMapper).updateById(logCaptor.capture());
        CategoryAuditLog finished = logCaptor.getValue();
        assertEquals(result.getCode(), finished.getAuditResult());
        assertEquals(100L, finished.getApproverId());
        assertNotNull(finished.getAuditTime());
    }
}
