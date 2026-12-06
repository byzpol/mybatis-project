package com.lab.cms.service;

import com.lab.cms.common.result.PageResult;
import com.lab.cms.dto.ApplyAuditDTO;
import com.lab.cms.dto.ApplyQueryDTO;
import com.lab.cms.dto.ApplySubmitDTO;
import com.lab.cms.vo.ApplyDetailVO;
import com.lab.cms.vo.ApplyStatsVO;
import com.lab.cms.vo.ApplyVO;

/**
 * 授权申请审批服务（本域主链路）。
 *
 * <pre>
 *   提交申请 ──▶ 领取（可选）──▶ 审批通过 ──▶ 授权/回收落库 ──▶ 失效鉴权缓存
 *        │             │
 *        │             └──▶ 审批驳回（必须填意见）
 *        └──▶ 申请人撤销
 * </pre>
 */
public interface ApplyService {

    /** 提交申请（角色申请 / 权限变更 / 权限回收），返回工单号 */
    String submit(ApplySubmitDTO dto);

    /** 工单分页（管理员视角，可看全部） */
    PageResult<ApplyVO> page(ApplyQueryDTO query);

    /** 工单详情（含审批时间线） */
    ApplyDetailVO detail(Long id);

    /** 领取工单（已申请 → 审批中，防止两人同时审） */
    void claim(Long id);

    /** 审批（通过则落库生效，驳回则留痕） */
    void audit(Long id, ApplyAuditDTO dto);

    /** 撤销（仅申请人本人，且工单未处理完） */
    void cancel(Long id);

    /** 我提交的工单 */
    PageResult<ApplyVO> myApplies(ApplyQueryDTO query);

    /** 待我审批的工单 */
    PageResult<ApplyVO> todo(ApplyQueryDTO query);

    /** 审批看板统计 */
    ApplyStatsVO stats();

    /**
     * 临时授权续期：基于一条即将到期/已到期的临时授权，生成一张新的临时授权工单。
     *
     * <p>不直接改 {@code end_time} 是有意的：延长权限同样属于"授权变更"，
     * 必须走审批并留痕，否则"续期"就成了绕过审批的后门。
     *
     * @param userRoleId 原授权记录 ID（sys_user_role.id）
     * @param days       续期天数（默认 7，最大 90）
     * @return 新工单号
     */
    String renewTemporaryGrant(Long userRoleId, Integer days);
}
