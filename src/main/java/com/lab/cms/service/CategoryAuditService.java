package com.lab.cms.service;

import com.lab.cms.common.result.PageResult;
import com.lab.cms.vo.CategoryAuditLogVO;

/**
 * 分类变更审批服务。
 *
 * <p>来源：B 的 {@code com.cms.service.CategoryAuditService}，迁包并改为返回 VO。
 *
 * <h2>审批流在本工程里的范围（重要）</h2>
 * <p>本工程<b>只对"新建分类"走审批</b>：新建 → 待审批(1) → 通过变已启用(2) / 驳回则删除占位。
 * 编辑、启停用、删除<b>仍然直接生效</b>，不产生审批单。
 *
 * <p>为什么不做全量审批（B 原设计是 5 种变更全走审批）：
 * <ol>
 *   <li>总纲第 6 条验收只要求"新建进待审批、审批通过变已启用"；</li>
 *   <li>全量审批意味着"管理员改个分类名也要等另一个管理员批"，
 *       课程项目里四个人都是管理员，等于自己批自己，徒增操作步骤；</li>
 *   <li>{@link com.lab.cms.common.enums.ChangeTypeEnum} 的 5 种取值和
 *       {@code CategoryAuditServiceImpl} 的 switch 分支<b>都保留了</b>，
 *       将来要开全量审批，只需在 update/delete 里补一行 {@code writeAuditLog}，
 *       不用重构。</li>
 * </ol>
 * <p>这条偏离已登记在《合并问题记录》D-03。
 *
 * <h2>谁能审批</h2>
 * <p>权限码 {@code category:audit}（种子数据里只授给了 ROLE_ADMIN）。
 * 注意"申请人不能审自己的单"这条<b>没有</b>硬性校验 —— B 也没做。
 * 课程项目里只有一个管理员账号会真正走审批，加这条会让演示卡住。
 * 若将来要多管理员，应在 {@code approve} 里加
 * {@code if (log.getApplicantId().equals(operatorId)) throw ...}。
 */
public interface CategoryAuditService {

    /**
     * 分页查询待审批记录（{@code audit_result = 0}，按申请时间正序）。
     * <p>正序是因为先提交的先处理，避免老申请一直压在后面。
     */
    PageResult<CategoryAuditLogVO> pagePending(int page, int size);

    /**
     * 分页查询全部审批留痕（含已通过/已驳回，按申请时间倒序）。
     * <p>倒序是因为查历史时最关心"最近批了什么"。
     */
    PageResult<CategoryAuditLogVO> pageHistory(int page, int size);

    /**
     * 审批通过：按快照让变更真正生效。
     *
     * @param logId      审批记录 ID（不是分类 ID，见 {@code AuditHandleDTO} 的类注释）
     * @param opinion    审批意见，可空
     * @param operatorId 审批人 ID
     */
    void approve(Long logId, String opinion, Long operatorId);

    /**
     * 审批驳回：变更不生效，按快照恢复；<b>意见必填</b>。
     *
     * @param logId      审批记录 ID
     * @param opinion    审批意见，必填
     * @param operatorId 审批人 ID
     */
    void reject(Long logId, String opinion, Long operatorId);
}
