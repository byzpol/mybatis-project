package com.cms.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.cms.entity.CategoryAuditLog;

/**
 * 分类变更审批业务接口。
 */
public interface CategoryAuditService {

    /** 分页查询待审批记录（按申请时间正序） */
    IPage<CategoryAuditLog> pagePending(int page, int size);

    /** 分页查询全部审批留痕（按申请时间倒序） */
    IPage<CategoryAuditLog> pageHistory(int page, int size);

    /** 审批通过：按快照执行变更并流转状态 */
    void approve(Long logId, String opinion);

    /** 审批驳回：按快照恢复，不执行变更 */
    void reject(Long logId, String opinion);
}
