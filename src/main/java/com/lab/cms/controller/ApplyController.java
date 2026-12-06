package com.lab.cms.controller;

import com.lab.cms.annotation.OperLog;
import com.lab.cms.annotation.RepeatSubmit;
import com.lab.cms.annotation.RequirePermission;
import com.lab.cms.common.enums.ApplyType;
import com.lab.cms.common.enums.OperType;
import com.lab.cms.common.result.PageResult;
import com.lab.cms.common.result.Result;
import com.lab.cms.dto.ApplyAuditDTO;
import com.lab.cms.dto.ApplyQueryDTO;
import com.lab.cms.dto.ApplySubmitDTO;
import com.lab.cms.service.ApplyService;
import com.lab.cms.vo.ApplyDetailVO;
import com.lab.cms.vo.ApplyLogVO;
import com.lab.cms.vo.ApplyStatsVO;
import com.lab.cms.vo.ApplyVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.util.List;

/**
 * 授权申请审批接口（本域主链路的入口）。
 *
 * <p>路径设计兼顾"通用"与"语义清晰"：
 * <ul>
 *   <li>{@code POST /api/v1/applies}：通用提交（{@code applyType} 区分三类）</li>
 *   <li>{@code POST /api/v1/applies/role | /permission | /recover}：语义化便捷入口，
 *       内部把 applyType 填好再走同一条链路 —— 前端不必记数字</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/applies")
public class ApplyController {

    @Autowired
    private ApplyService applyService;

    /** 通用提交 */
    @PostMapping
    @RequirePermission("system:apply:submit")
    @OperLog(module = "审批中心", type = OperType.CREATE, desc = "提交授权申请")
    @RepeatSubmit
    public Result<String> submit(@Valid @RequestBody ApplySubmitDTO dto) {
        String applyNo = applyService.submit(dto);
        return Result.success("申请已提交，工单号 " + applyNo, applyNo);
    }

    /** 提交角色申请（便捷入口） */
    @PostMapping("/role")
    @RequirePermission("system:apply:submit")
    @OperLog(module = "审批中心", type = OperType.CREATE, desc = "提交角色申请")
    @RepeatSubmit
    public Result<String> submitRoleApply(@Valid @RequestBody ApplySubmitDTO dto) {
        dto.setApplyType(ApplyType.ROLE_APPLY.getCode());
        String applyNo = applyService.submit(dto);
        return Result.success("角色申请已提交，工单号 " + applyNo, applyNo);
    }

    /** 提交权限变更申请（便捷入口） */
    @PostMapping("/permission")
    @RequirePermission("system:apply:submit")
    @OperLog(module = "审批中心", type = OperType.CREATE, desc = "提交权限变更申请")
    @RepeatSubmit
    public Result<String> submitPermChange(@Valid @RequestBody ApplySubmitDTO dto) {
        dto.setApplyType(ApplyType.PERM_CHANGE.getCode());
        String applyNo = applyService.submit(dto);
        return Result.success("权限变更申请已提交，工单号 " + applyNo, applyNo);
    }

    /**
     * 提交临时授权申请（带生效期与到期时间，到期自动回收）。
     *
     * <p>与角色申请走同一套状态机与审批接口，只是多带了 {@code startTime / endTime}。
     * 时间窗规则：到期必填、不得早于当前、有效期 10 秒 ~ 90 天（见 TemporaryGrantPolicy）。
     */
    @PostMapping("/temporary")
    @RequirePermission("system:apply:submit")
    @RepeatSubmit
    @OperLog(module = "审批中心", type = OperType.CREATE, desc = "提交临时授权申请")
    public Result<String> submitTemporary(@Valid @RequestBody ApplySubmitDTO dto) {
        dto.setApplyType(ApplyType.TEMP_GRANT.getCode());
        String applyNo = applyService.submit(dto);
        return Result.success("临时授权申请已提交，工单号 " + applyNo, applyNo);
    }
    /** 提交权限回收申请（便捷入口） */
    @PostMapping("/recover")
    @RequirePermission("system:apply:recover")
    @OperLog(module = "审批中心", type = OperType.CREATE, desc = "提交权限回收申请")
    @RepeatSubmit
    public Result<String> submitRecover(@Valid @RequestBody ApplySubmitDTO dto) {
        dto.setApplyType(ApplyType.PERM_RECOVER.getCode());
        String applyNo = applyService.submit(dto);
        return Result.success("回收申请已提交，工单号 " + applyNo, applyNo);
    }

    /** 工单分页（管理员视角） */
    @GetMapping
    @RequirePermission("system:apply:list")
    public Result<PageResult<ApplyVO>> page(ApplyQueryDTO query) {
        return Result.success(applyService.page(query));
    }

    /** 我提交的工单 */
    @GetMapping("/my")
    public Result<PageResult<ApplyVO>> myApplies(ApplyQueryDTO query) {
        return Result.success(applyService.myApplies(query));
    }

    /** 待我审批的工单 */
    @GetMapping("/todo")
    @RequirePermission("system:apply:audit")
    public Result<PageResult<ApplyVO>> todo(ApplyQueryDTO query) {
        return Result.success(applyService.todo(query));
    }

    /** 审批看板统计 */
    @GetMapping("/stats")
    @RequirePermission("system:apply:stats")
    public Result<ApplyStatsVO> stats() {
        return Result.success(applyService.stats());
    }

    /** 工单详情（含审批时间线、能否审批） */
    @GetMapping("/{id}")
    @RequirePermission("system:apply:list")
    public Result<ApplyDetailVO> detail(@PathVariable("id") Long id) {
        return Result.success(applyService.detail(id));
    }

    /** 单独取时间线（前端"审批流程"抽屉用） */
    @GetMapping("/{id}/timeline")
    @RequirePermission("system:apply:list")
    public Result<List<ApplyLogVO>> timeline(@PathVariable("id") Long id) {
        return Result.success(applyService.detail(id).getTimeline());
    }

    /** 领取工单（已申请 → 审批中） */
    @PutMapping("/{id}/claim")
    @RequirePermission("system:apply:claim")
    @OperLog(module = "审批中心", type = OperType.UPDATE, desc = "领取审批工单")
    public Result<Void> claim(@PathVariable("id") Long id) {
        applyService.claim(id);
        return Result.success("已领取", null);
    }

    /** 审批（通过则落库生效并刷新鉴权缓存；驳回必须填意见） */
    @PutMapping("/{id}/audit")
    @RequirePermission("system:apply:audit")
    @OperLog(module = "审批中心", type = OperType.AUDIT, desc = "审批授权工单")
    public Result<Void> audit(@PathVariable("id") Long id,
                              @Valid @RequestBody ApplyAuditDTO dto) {
        applyService.audit(id, dto);
        return Result.success(dto.getPass() ? "审批通过，授权已生效" : "已驳回", null);
    }

    /** 撤销（申请人本人） */
    @PutMapping("/{id}/cancel")
    @RequirePermission("system:apply:cancel")
    @OperLog(module = "审批中心", type = OperType.UPDATE, desc = "撤销审批工单")
    public Result<Void> cancel(@PathVariable("id") Long id) {
        applyService.cancel(id);
        return Result.success("已撤销", null);
    }
}
