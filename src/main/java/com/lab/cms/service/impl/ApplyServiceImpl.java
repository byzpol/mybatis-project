package com.lab.cms.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.metadata.OrderItem;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lab.cms.common.constant.LoginUser;
import com.lab.cms.common.enums.ApplyStatus;
import com.lab.cms.common.enums.ApplyType;
import com.lab.cms.common.exception.BusinessException;
import com.lab.cms.common.exception.ErrorCode;
import com.lab.cms.common.result.PageResult;
import com.lab.cms.config.CurrentUserArgumentResolver;
import com.lab.cms.dto.ApplyAuditDTO;
import com.lab.cms.dto.ApplyQueryDTO;
import com.lab.cms.dto.ApplySubmitDTO;
import com.lab.cms.entity.SysApplyApproval;
import com.lab.cms.entity.SysApplyApprovalLog;
import com.lab.cms.entity.SysPermission;
import com.lab.cms.entity.SysRole;
import com.lab.cms.entity.SysUser;
import com.lab.cms.entity.SysUserRole;
import com.lab.cms.mapper.SysApplyApprovalLogMapper;
import com.lab.cms.mapper.SysApplyApprovalMapper;
import com.lab.cms.mapper.SysPermissionMapper;
import com.lab.cms.mapper.SysRoleMapper;
import com.lab.cms.mapper.SysRolePermissionMapper;
import com.lab.cms.mapper.SysUserMapper;
import com.lab.cms.mapper.SysUserRoleMapper;
import com.lab.cms.service.ApplyService;
import com.lab.cms.service.PermissionCacheService;
import com.lab.cms.service.TemporaryGrantPolicy;
import com.lab.cms.vo.ApplyDetailVO;
import com.lab.cms.vo.ApplyLogVO;
import com.lab.cms.vo.ApplyStatsVO;
import com.lab.cms.vo.ApplyVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 授权申请审批服务实现 —— 本域主链路的核心。
 *
 * <h3>四道关键设计</h3>
 * <ol>
 *   <li><b>状态机集中判定</b>：每次状态变化都走 {@link #assertCanTransit}，
 *       双击、重复审批、已驳回再通过都会在这里被 409 拦掉。</li>
 *   <li><b>审批与生效在同一事务</b>：状态改成功但授权没落库，是最难发现的一类脏数据。</li>
 *   <li><b>生效后立即失效鉴权缓存</b>：否则"回收"要等缓存过期才真正生效。</li>
 *   <li><b>每一步都写流水</b>：提交/领取/通过/驳回/撤销/生效，
 *       时间线是"回收留痕"的对外证据。</li>
 * </ol>
 */
@Service
public class ApplyServiceImpl implements ApplyService {

    private static final Logger log = LoggerFactory.getLogger(ApplyServiceImpl.class);

    private static final DateTimeFormatter NO_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd");

    @Autowired
    private SysApplyApprovalMapper applyMapper;

    @Autowired
    private SysApplyApprovalLogMapper applyLogMapper;

    @Autowired
    private SysUserMapper sysUserMapper;

    @Autowired
    private SysRoleMapper sysRoleMapper;

    @Autowired
    private SysPermissionMapper sysPermissionMapper;

    @Autowired
    private SysUserRoleMapper sysUserRoleMapper;

    @Autowired
    private SysRolePermissionMapper sysRolePermissionMapper;

    @Autowired
    private PermissionCacheService permissionCacheService;

    /** 临时授权时间窗规则（纯逻辑，单测覆盖） */
    @Autowired
    private TemporaryGrantPolicy temporaryGrantPolicy;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public String submit(ApplySubmitDTO dto) {
        LoginUser current = requireLoginUser();
        ApplyType type = ApplyType.of(dto.getApplyType());
        if (type == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "申请类型只能是 1/2/3/4");
        }

        SysApplyApproval apply = new SysApplyApproval();
        apply.setApplyType(type.getCode());
        apply.setApplicantId(current.getUserId());
        apply.setApplyReason(dto.getReason());
        apply.setStatus(ApplyStatus.SUBMITTED.getCode());

        switch (type) {
            case ROLE_APPLY:
                fillRoleApply(apply, dto, current);
                break;
            case PERM_CHANGE:
                fillPermChangeApply(apply, dto, current);
                break;
            case PERM_RECOVER:
                fillPermRecoverApply(apply, dto, current);
                break;
            case TEMP_GRANT:
                fillTempGrantApply(apply, dto, current);
                break;
            default:
                throw new BusinessException(ErrorCode.PARAM_ERROR, "不支持的申请类型");
        }

        return persistApply(apply, current, type.getDesc());
    }

    /**
     * 落库一张已填充好的工单（提交与续期共用）。
     *
     * <p>抽出来的原因：续期本质上也是"提交一张临时授权工单"，
     * 重复申请拦截、工单号生成、流水写入三件事不该写两遍。
     */
    private String persistApply(SysApplyApproval apply, LoginUser current, String sceneDesc) {
        // 同一申请人 + 同类型 + 同目标 的重复申请拦截（避免刷单、也避免审批人重复劳动）
        Long duplicated = applyMapper.selectCount(new QueryWrapper<SysApplyApproval>()
                .eq("applicant_id", apply.getApplicantId())
                .eq("apply_type", apply.getApplyType())
                .in("status", ApplyStatus.SUBMITTED.getCode(), ApplyStatus.PROCESSING.getCode())
                .eq(apply.getTargetRoleId() != null, "target_role_id", apply.getTargetRoleId()));
        if (duplicated != null && duplicated > 0) {
            throw new BusinessException(ErrorCode.APPLY_DUPLICATE);
        }

        apply.setApplyNo(nextApplyNo());
        applyMapper.insert(apply);
        writeLog(apply.getId(), SysApplyApprovalLog.ACTION_SUBMIT, current,
                "提交" + sceneDesc + "：" + apply.getApplyReason());

        log.info("提交{} | applyNo={} | 申请人={} | 内容={} | 理由={}",
                sceneDesc, apply.getApplyNo(), current.getUsername(),
                apply.getApplyContent(), apply.getApplyReason());
        return apply.getApplyNo();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public String renewTemporaryGrant(Long userRoleId, Integer days) {
        LoginUser current = requireLoginUser();
        SysUserRole grant = userRoleId == null ? null : sysUserRoleMapper.selectById(userRoleId);
        if (grant == null || grant.getEndTime() == null) {
            throw new BusinessException(ErrorCode.TEMP_GRANT_NOT_FOUND);
        }
        // 只有本人或超管可以续期（管理员代续常见于"员工休假回来发现权限过期"）
        boolean self = current.getUserId().equals(grant.getUserId());
        if (!self && !Boolean.TRUE.equals(current.getSuperAdmin())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "只能为自己的临时授权续期");
        }

        LocalDateTime now = LocalDateTime.now();
        // 未过期 → 从原到期时间接续（无缝）；已过期 → 从现在开始
        LocalDateTime start = grant.getEndTime().isAfter(now) ? grant.getEndTime() : now;
        int safeDays = (days == null || days <= 0) ? 7 : Math.min(days, 90);
        LocalDateTime end = start.plusDays(safeDays);
        temporaryGrantPolicy.validate(start, end, now);

        SysApplyApproval apply = new SysApplyApproval();
        apply.setApplyType(ApplyType.TEMP_GRANT.getCode());
        apply.setApplicantId(current.getUserId());
        apply.setTargetUserId(grant.getUserId());
        apply.setTargetRoleId(grant.getRoleId());
        apply.setApplyContent(String.valueOf(grant.getRoleId()));
        // 记录"这是哪条授权的续期"，便于追溯续期链
        apply.setBeforeContent("renewOf:" + userRoleId);
        apply.setEffectStartTime(start);
        apply.setEffectEndTime(end);
        apply.setApplyReason("临时授权续期 " + safeDays + " 天（原授权至 " + grant.getEndTime() + "）");
        apply.setStatus(ApplyStatus.SUBMITTED.getCode());

        log.info("提交临时授权续期 | userRoleId={} | userId={} | roleId={} | {} → {}",
                userRoleId, grant.getUserId(), grant.getRoleId(), start, end);
        return persistApply(apply, current, "临时授权续期");
    }

    @Override
    public PageResult<ApplyVO> page(ApplyQueryDTO query) {
        query.normalize();
        query.checkSortFieldIn("id", "create_time", "approve_time");
        if (!query.hasSortField()) {
            query.setSortField("create_time");
            query.setSortOrder("desc");
        }
        LoginUser current = requireLoginUser();
        // 四个 LEFT JOIN 的联表查询：排序列必须带别名（如 a.create_time），否则列名歧义
        Page<ApplyVO> mpPage = new Page<>(query.getPage(), query.getSize());
        boolean asc = "asc".equalsIgnoreCase(query.getSortOrder());
        mpPage.addOrder(asc ? OrderItem.asc("a." + query.getSortField())
                : OrderItem.desc("a." + query.getSortField()));
        IPage<ApplyVO> page = applyMapper.selectApplyPage(mpPage, query,
                current.getUserId(), Boolean.TRUE.equals(current.getSuperAdmin()));
        fillDesc(page.getRecords());
        return PageResult.of(page);
    }

    @Override
    public ApplyDetailVO detail(Long id) {
        SysApplyApproval apply = requireApply(id);
        ApplyVO vo = applyMapper.selectApplyDetailById(id);
        if (vo == null) {
            throw new BusinessException(ErrorCode.APPLY_NOT_FOUND);
        }
        fillDesc(java.util.Collections.singletonList(vo));

        ApplyDetailVO detailVO = new ApplyDetailVO();
        detailVO.setId(vo.getId());
        detailVO.setApplyNo(vo.getApplyNo());
        detailVO.setApplyType(vo.getApplyType());
        detailVO.setApplyTypeDesc(vo.getApplyTypeDesc());
        detailVO.setApplicantId(vo.getApplicantId());
        detailVO.setApplicantName(vo.getApplicantName());
        detailVO.setTargetUserId(vo.getTargetUserId());
        detailVO.setTargetUserName(vo.getTargetUserName());
        detailVO.setTargetRoleId(vo.getTargetRoleId());
        detailVO.setTargetRoleName(vo.getTargetRoleName());
        detailVO.setApplyContent(vo.getApplyContent());
        detailVO.setContentDesc(vo.getContentDesc());
        detailVO.setBeforeContent(vo.getBeforeContent());
        detailVO.setApplyReason(vo.getApplyReason());
        detailVO.setStatus(vo.getStatus());
        detailVO.setStatusDesc(vo.getStatusDesc());
        detailVO.setApproverId(vo.getApproverId());
        detailVO.setApproverName(vo.getApproverName());
        detailVO.setApproveOpinion(vo.getApproveOpinion());
        detailVO.setApproveTime(vo.getApproveTime());
        detailVO.setCreateTime(vo.getCreateTime());
        detailVO.setVersion(vo.getVersion());

        // 时间线
        List<ApplyLogVO> timeline = applyLogMapper.selectByApplyId(id).stream()
                .map(this::toLogVO).collect(Collectors.toList());
        detailVO.setTimeline(timeline);

        // 前端按钮可用性：后端也给一份判断，避免"按钮能点但一调就 403"
        LoginUser current = CurrentUserArgumentResolver.getCurrentUser();
        String reason = null;
        if (current == null) {
            reason = "未登录";
        } else if (apply.getApplicantId().equals(current.getUserId())) {
            reason = "不能审批自己提交的工单";
        } else if (apply.getStatus() != ApplyStatus.SUBMITTED.getCode()
                && apply.getStatus() != ApplyStatus.PROCESSING.getCode()) {
            reason = "工单状态：" + ApplyStatus.of(apply.getStatus()).getTag();
        } else if (apply.getApproverId() != null && !apply.getApproverId().equals(current.getUserId())) {
            reason = "工单已被他人领取";
        }
        detailVO.setCanAudit(reason == null);
        detailVO.setCannotAuditReason(reason);
        return detailVO;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void claim(Long id) {
        SysApplyApproval apply = requireApply(id);
        LoginUser current = requireLoginUser();
        if (apply.getApplicantId().equals(current.getUserId())) {
            throw new BusinessException(ErrorCode.CANNOT_AUDIT_SELF);
        }
        assertCanTransit(apply.getStatus(), ApplyStatus.PROCESSING);
        if (apply.getApproverId() != null && !apply.getApproverId().equals(current.getUserId())) {
            throw new BusinessException(ErrorCode.APPLY_CLAIMED_BY_OTHER);
        }

        SysApplyApproval update = new SysApplyApproval();
        update.setId(id);
        update.setVersion(apply.getVersion());
        update.setStatus(ApplyStatus.PROCESSING.getCode());
        update.setApproverId(current.getUserId());
        updateWithLock(update, apply);
        writeLog(id, SysApplyApprovalLog.ACTION_CLAIM, current, "领取工单");
        log.info("领取工单 | applyNo={} | 审批人={}", apply.getApplyNo(), current.getUsername());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void audit(Long id, ApplyAuditDTO dto) {
        SysApplyApproval apply = requireApply(id);
        LoginUser current = requireLoginUser();

        if (apply.getApplicantId().equals(current.getUserId())) {
            throw new BusinessException(ErrorCode.CANNOT_AUDIT_SELF);
        }
        if (dto.getPass() == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "审批结论不能为空");
        }

        ApplyStatus target = dto.getPass() ? ApplyStatus.APPROVED : ApplyStatus.REJECTED;
        // 允许"未领取直接审批"（单人审批场景），通过或驳回都行，此时自动认领。
        // 若工单已在审批中，则严格走状态机校验。
        if (apply.getStatus().equals(ApplyStatus.SUBMITTED.getCode())) {
            if (apply.getApproverId() != null && !apply.getApproverId().equals(current.getUserId())) {
                throw new BusinessException(ErrorCode.APPLY_CLAIMED_BY_OTHER);
            }
        } else {
            assertCanTransit(apply.getStatus(), target);
        }

        String opinion = trimToNull(dto.getOpinion());
        if (!dto.getPass() && opinion == null) {
            throw new BusinessException(ErrorCode.APPLY_OPINION_REQUIRED);
        }

        // ---- 1. 落审批结果 ----
        SysApplyApproval update = new SysApplyApproval();
        update.setId(id);
        update.setVersion(apply.getVersion());
        update.setStatus(target.getCode());
        update.setApproverId(current.getUserId());
        update.setApproveOpinion(opinion);
        update.setApproveTime(LocalDateTime.now());
        updateWithLock(update, apply);

        // ---- 2. 通过则立即生效（与审批同事务）----
        if (dto.getPass()) {
            String effect = applyEffect(apply, current);
            writeLog(id, SysApplyApprovalLog.ACTION_EFFECT, current, effect);
            log.info("工单生效 | applyNo={} | {}", apply.getApplyNo(), effect);
        }

        writeLog(id, dto.getPass() ? SysApplyApprovalLog.ACTION_APPROVE
                        : SysApplyApprovalLog.ACTION_REJECT,
                current, opinion == null ? "同意" : opinion);
        log.info("审批{} | applyNo={} | 审批人={} | 意见={}",
                dto.getPass() ? "通过" : "驳回", apply.getApplyNo(), current.getUsername(), opinion);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void cancel(Long id) {
        SysApplyApproval apply = requireApply(id);
        LoginUser current = requireLoginUser();
        if (!apply.getApplicantId().equals(current.getUserId())
                && !Boolean.TRUE.equals(current.getSuperAdmin())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "只能撤销自己提交的申请");
        }
        assertCanTransit(apply.getStatus(), ApplyStatus.CANCELED);

        SysApplyApproval update = new SysApplyApproval();
        update.setId(id);
        update.setVersion(apply.getVersion());
        update.setStatus(ApplyStatus.CANCELED.getCode());
        updateWithLock(update, apply);
        writeLog(id, SysApplyApprovalLog.ACTION_CANCEL, current,
                apply.getApplicantId().equals(current.getUserId()) ? "申请人撤销" : "管理员撤销");
        log.info("撤销工单 | applyNo={} | 操作人={}", apply.getApplyNo(), current.getUsername());
    }

    @Override
    public PageResult<ApplyVO> myApplies(ApplyQueryDTO query) {
        query.setOnlyMine(true);
        query.setOnlyTodo(false);
        return page(query);
    }

    @Override
    public PageResult<ApplyVO> todo(ApplyQueryDTO query) {
        query.setOnlyTodo(true);
        query.setOnlyMine(false);
        return page(query);
    }

    @Override
    public ApplyStatsVO stats() {
        ApplyStatsVO stats = applyMapper.selectStats();
        if (stats == null) {
            stats = new ApplyStatsVO();
        }
        long handled = nvl(stats.getApproved()) + nvl(stats.getRejected());
        stats.setApproveRate(handled == 0 ? 0.0
                : Math.round(nvl(stats.getApproved()) * 10000.0 / handled) / 100.0);
        return stats;
    }

    // ==================== 申请三类的字段填充 ====================

    /** 角色申请：申请人给自己申角色 */
    private void fillRoleApply(SysApplyApproval apply, ApplySubmitDTO dto, LoginUser current) {
        List<Long> roleIds = dto.getRoleIds();
        if (roleIds == null || roleIds.isEmpty()) {
            if (dto.getTargetRoleId() == null) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "请至少选择一个要申请的角色");
            }
            roleIds = java.util.Collections.singletonList(dto.getTargetRoleId());
        }
        validateRoles(roleIds);
        // ⚠️ 不允许把 ROLE_ADMIN 作为申请目标：超管在权限判断处走特权短路，
        // 一旦"普通用户提工单 → 管理员顺手点通过"就能把人变成超管，
        // 而这条链路上没有任何一处像授权接口那样拦 ROLE_ADMIN（真机巡检踩到过：
        // author 提交 targetRoleId=ROLE_ADMIN 的工单，管理员批准后 author 真的拿到了 ROLE_ADMIN）。
        // 要提人就该走 PUT /users/{id}/roles 这条显式的管理动作，别混在审批流里。
        for (Long roleId : roleIds) {
            SysRole target = sysRoleMapper.selectById(roleId);
            if (target != null
                    && com.lab.cms.common.constant.SessionConstant.ROLE_ADMIN.equals(target.getRoleCode())) {
                throw new BusinessException(ErrorCode.CANNOT_GRANT_SUPER_ADMIN,
                        "超级管理员的角色不能通过审批工单获得，请由管理员在用户管理里直接分配");
            }
        }
        // 已经拥有的角色不需要再申请
        List<Long> owned = sysUserRoleMapper.selectRoleIdsByUserId(current.getUserId());
        List<Long> already = roleIds.stream().filter(owned::contains).collect(Collectors.toList());
        if (!already.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "你已经拥有角色： " + joinRoleNames(already) + "，无需重复申请");
        }
        apply.setTargetUserId(current.getUserId());
        apply.setTargetRoleId(roleIds.get(0));
        apply.setApplyContent(joinIds(roleIds));
    }

    /** 权限变更：给某个角色调整权限清单 */
    private void fillPermChangeApply(SysApplyApproval apply, ApplySubmitDTO dto, LoginUser current) {
        if (dto.getTargetRoleId() == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "权限变更必须指定目标角色");
        }
        SysRole role = sysRoleMapper.selectById(dto.getTargetRoleId());
        if (role == null) {
            throw new BusinessException(ErrorCode.ROLE_NOT_FOUND);
        }
        if (com.lab.cms.common.constant.SessionConstant.ROLE_ADMIN.equals(role.getRoleCode())) {
            throw new BusinessException(ErrorCode.CANNOT_GRANT_SUPER_ADMIN);
        }
        if (dto.getPermissionIds() == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "权限变更必须给出最终权限清单");
        }
        if (!dto.getPermissionIds().isEmpty()) {
            List<SysPermission> perms = sysPermissionMapper.selectBatchIds(dto.getPermissionIds());
            if (perms.size() != new LinkedHashSet<>(dto.getPermissionIds()).size()) {
                throw new BusinessException(ErrorCode.PERMISSION_NOT_FOUND, "存在不存在的权限ID");
            }
        }
        apply.setTargetUserId(current.getUserId());
        apply.setTargetRoleId(role.getId());
        apply.setApplyContent(joinIds(dto.getPermissionIds()));
        // 变更前快照：审批面板上能直接对比"改前 / 改后"
        String before = sysPermissionMapper.selectCodesByRoleId(role.getId());
        apply.setBeforeContent(before == null ? "" : before);
    }

    /** 权限回收：收回某用户持有的角色 */
    private void fillPermRecoverApply(SysApplyApproval apply, ApplySubmitDTO dto, LoginUser current) {
        if (dto.getTargetUserId() == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "权限回收必须指定目标用户");
        }
        SysUser targetUser = sysUserMapper.selectById(dto.getTargetUserId());
        if (targetUser == null) {
            throw new BusinessException(ErrorCode.USER_NOT_FOUND);
        }
        if (dto.getRoleIds() == null || dto.getRoleIds().isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "请至少选择一个要回收的角色");
        }
        List<Long> owned = sysUserRoleMapper.selectRoleIdsByUserId(dto.getTargetUserId());
        List<Long> toRevoke = dto.getRoleIds().stream().filter(owned::contains).collect(Collectors.toList());
        if (toRevoke.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "目标用户并未持有这些角色");
        }
        apply.setTargetUserId(dto.getTargetUserId());
        apply.setTargetRoleId(toRevoke.get(0));
        apply.setApplyContent(joinIds(toRevoke));
        apply.setBeforeContent(joinIds(owned));
    }

    /**
     * 临时授权：给用户授一个带生效期与到期时间的角色。
     *
     * <p>与「角色申请」相比多了时间维度：到期后由 {@code GrantExpireService} 自动回收。
     * 因此这里必须<b>校验时间窗</b>（不能是过去的、不能超过上限），
     * 否则会发出一个"审批完就已过期"的授权。
     */
    private void fillTempGrantApply(SysApplyApproval apply, ApplySubmitDTO dto, LoginUser current) {
        List<Long> roleIds = dto.getRoleIds();
        if (roleIds == null || roleIds.isEmpty()) {
            if (dto.getTargetRoleId() == null) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "请至少选择一个要临时授予的角色");
            }
            roleIds = java.util.Collections.singletonList(dto.getTargetRoleId());
        }
        validateRoles(roleIds);

        // 已经有永久角色就没必要再申请临时的（容易出现"到期回收把永久角色一起删了"的误解）
        List<Long> owned = sysUserRoleMapper.selectRoleIdsByUserId(current.getUserId());
        List<Long> already = roleIds.stream().filter(owned::contains).collect(Collectors.toList());
        if (!already.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "你已经拥有角色：" + joinRoleNames(already) + "，无需临时授权");
        }

        // 时间窗校验（纯规则类，单测覆盖）
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime[] window = temporaryGrantPolicy.validate(dto.getStartTime(), dto.getEndTime(), now);

        apply.setTargetUserId(current.getUserId());
        apply.setTargetRoleId(roleIds.get(0));
        apply.setApplyContent(joinIds(roleIds));
        apply.setEffectStartTime(window[0]);
        apply.setEffectEndTime(window[1]);
    }

    // ==================== 生效逻辑 ====================

    /**
     * 审批通过后落库。
     *
     * @return 生效描述（写进审批流水与日志）
     */
    private String applyEffect(SysApplyApproval apply, LoginUser current) {
        ApplyType type = ApplyType.of(apply.getApplyType());
        List<Long> ids = parseIds(apply.getApplyContent());
        Long operatorId = current.getUserId();

        if (type == ApplyType.ROLE_APPLY) {
            // 防御性兜底：历史工单里可能存着 ROLE_ADMIN（本规则上线前提交的），审批时也要拦住
            for (Long rid : ids) {
                SysRole targetRole = sysRoleMapper.selectById(rid);
                if (targetRole != null
                        && com.lab.cms.common.constant.SessionConstant.ROLE_ADMIN.equals(targetRole.getRoleCode())) {
                    throw new BusinessException(ErrorCode.CANNOT_GRANT_SUPER_ADMIN,
                            "工单里包含超级管理员角色，不能审批通过");
                }
            }
            Long targetUserId = apply.getTargetUserId() == null ? apply.getApplicantId() : apply.getTargetUserId();
            List<Long> already = sysUserRoleMapper.selectRoleIdsByUserId(targetUserId);
            List<Long> toAdd = ids.stream().filter(id -> !already.contains(id)).collect(Collectors.toList());
            if (!toAdd.isEmpty()) {
                sysUserRoleMapper.insertBatch(targetUserId, toAdd, operatorId, LocalDateTime.now());
            }
            // 授权落库 → 立刻失效该用户鉴权缓存（"授权后立即生效"）
            permissionCacheService.evict(targetUserId);
            return String.format("授权落库：用户#%d 新增角色 %s", targetUserId, joinRoleNames(toAdd));
        }

        if (type == ApplyType.PERM_CHANGE) {
            Long roleId = apply.getTargetRoleId();
            sysRolePermissionMapper.deleteByRoleId(roleId);
            if (!ids.isEmpty()) {
                sysRolePermissionMapper.insertBatch(roleId, ids, operatorId, LocalDateTime.now());
            }
            permissionCacheService.evictByRoleId(roleId);
            return String.format("权限变更落库：角色#%d 当前共 %d 个权限点（改前：%s）",
                    roleId, ids.size(), apply.getBeforeContent());
        }

        if (type == ApplyType.PERM_RECOVER) {
            Long targetUserId = apply.getTargetUserId();
            List<Long> owned = sysUserRoleMapper.selectRoleIdsByUserId(targetUserId);
            List<Long> remain = owned.stream().filter(id -> !ids.contains(id)).collect(Collectors.toList());
            sysUserRoleMapper.deleteByUserId(targetUserId);
            if (!remain.isEmpty()) {
                sysUserRoleMapper.insertBatch(targetUserId, remain, operatorId, LocalDateTime.now());
            }
            permissionCacheService.evict(targetUserId);
            return String.format("权限回收落库：用户#%d 移除角色 %s，保留 %s",
                    targetUserId, joinRoleNames(ids), remain.isEmpty() ? "无" : joinRoleNames(remain));
        }

        if (type == ApplyType.TEMP_GRANT) {
            Long targetUserId = apply.getTargetUserId() == null ? apply.getApplicantId() : apply.getTargetUserId();
            LocalDateTime now = LocalDateTime.now();
            LocalDateTime endTime = apply.getEffectEndTime();
            // 审批拖太久导致"批完就过期"：直接拒绝生效，让人重新申请，而不是发一个空授权
            if (endTime == null || !endTime.isAfter(now)) {
                throw new BusinessException(ErrorCode.PARAM_ERROR,
                        "该临时授权的有效期已过，请驳回并让申请人重新提交");
            }
            LocalDateTime startTime = apply.getEffectStartTime() == null ? now : apply.getEffectStartTime();

            List<Long> already = sysUserRoleMapper.selectRoleIdsByUserId(targetUserId);
            List<Long> toAdd = ids.stream().filter(id -> !already.contains(id)).collect(Collectors.toList());
            if (!toAdd.isEmpty()) {
                sysUserRoleMapper.insertTemporaryBatch(targetUserId, toAdd, startTime, endTime,
                        apply.getId(), operatorId, LocalDateTime.now());
            }
            // 授权落库 → 立刻失效缓存，让临时权限马上生效
            permissionCacheService.evict(targetUserId);
            return String.format("临时授权落库：用户#%d 获得角色 %s，生效 %s，到期 %s（到期自动回收）",
                    targetUserId, joinRoleNames(toAdd), startTime, endTime);
        }

        return "生效";
    }

    // ==================== 私有方法 ====================

    private LoginUser requireLoginUser() {
        LoginUser current = CurrentUserArgumentResolver.getCurrentUser();
        if (current == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        return current;
    }

    /**
     * 带乐观锁的状态更新。
     *
     * <p>两个管理员同时点"通过"时，只有一条 {@code UPDATE ... WHERE id=? AND version=?} 会成功
     * （受影响行数为 1），另一条拿到 0 行 —— 此时必须报"工单已被处理"，
     * 而不是静默当作成功（静默会导致同一工单被执行两次授权）。
     *
     * <p>⚠️ 版本号必须来自<b>本次读到的</b>实体（{@code apply.getVersion()}），
     * 不能自己 +1，否则第一次写就会 0 行。
     */
    private void updateWithLock(SysApplyApproval update, SysApplyApproval current) {
        int rows = applyMapper.updateById(update);
        if (rows == 0) {
            log.warn("工单状态更新失败（乐观锁冲突）| applyNo={} | version={}",
                    current.getApplyNo(), current.getVersion());
            throw new BusinessException(ErrorCode.APPLY_ALREADY_HANDLED,
                    "该工单已被其他管理员处理，请刷新后再试");
        }
    }

    private SysApplyApproval requireApply(Long id) {
        SysApplyApproval apply = id == null ? null : applyMapper.selectById(id);
        if (apply == null) {
            throw new BusinessException(ErrorCode.APPLY_NOT_FOUND);
        }
        return apply;
    }

    /**
     * 状态机校验（所有状态变更的唯一入口）。
     */
    private void assertCanTransit(Integer fromCode, ApplyStatus target) {
        ApplyStatus from = ApplyStatus.of(fromCode);
        if (from == null || !from.canTransitTo(target)) {
            throw new BusinessException(ErrorCode.APPLY_STATUS_ILLEGAL,
                    String.format("工单当前状态为「%s」，不能变更为「%s」",
                            from == null ? "未知" : from.getDesc(), target.getDesc()));
        }
    }

    /**
     * 生成工单号：AP + yyyyMMdd + 4 位当日流水。
     * <p>方法加锁的原因：并发提交时两个线程会读到同一个 MAX，导致唯一索引冲突。
     * 单机加锁即可解决；多实例部署应改成 Redis 自增或数据库序列。
     */
    private synchronized String nextApplyNo() {
        String prefix = "AP" + LocalDate.now().format(NO_DATE_FORMAT);
        String max = applyMapper.selectMaxApplyNoByPrefix(prefix);
        int seq = 1;
        if (max != null && max.length() > prefix.length()) {
            try {
                seq = Integer.parseInt(max.substring(prefix.length())) + 1;
            } catch (NumberFormatException e) {
                log.warn("工单号解析失败，重置流水号 | maxNo={}", max);
            }
        }
        return prefix + String.format("%04d", seq);
    }

    private void writeLog(Long applyId, String action, LoginUser operator, String opinion) {
        SysApplyApprovalLog logEntry = new SysApplyApprovalLog();
        logEntry.setApplyId(applyId);
        logEntry.setAction(action);
        logEntry.setOperatorId(operator == null ? null : operator.getUserId());
        logEntry.setOperatorName(operator == null ? "系统" : operator.getNickname());
        logEntry.setOpinion(opinion);
        logEntry.setCreateTime(LocalDateTime.now());
        applyLogMapper.insert(logEntry);
    }

    /** 补齐前端要的中文描述 */
    private void fillDesc(List<ApplyVO> records) {
        if (records == null || records.isEmpty()) {
            return;
        }
        for (ApplyVO vo : records) {
            ApplyType type = ApplyType.of(vo.getApplyType());
            vo.setApplyTypeDesc(type == null ? "未知" : type.getDesc());
            ApplyStatus status = ApplyStatus.of(vo.getStatus());
            vo.setStatusDesc(status == null ? "未知" : status.getTag());
            List<Long> ids = parseIds(vo.getApplyContent());
            if (type == ApplyType.PERM_CHANGE) {
                vo.setContentDesc(joinPermissionNames(ids));
            } else {
                vo.setContentDesc(joinRoleNames(ids));
            }
        }
    }

    private ApplyLogVO toLogVO(SysApplyApprovalLog entry) {
        ApplyLogVO vo = new ApplyLogVO();
        vo.setId(entry.getId());
        vo.setAction(entry.getAction());
        vo.setActionDesc(actionDesc(entry.getAction()));
        vo.setOperatorId(entry.getOperatorId());
        vo.setOperatorName(entry.getOperatorName());
        vo.setOpinion(entry.getOpinion());
        vo.setCreateTime(entry.getCreateTime());
        return vo;
    }

    private String actionDesc(String action) {
        if (action == null) {
            return "未知";
        }
        switch (action) {
            case SysApplyApprovalLog.ACTION_SUBMIT:
                return "提交申请";
            case SysApplyApprovalLog.ACTION_CLAIM:
                return "领取工单";
            case SysApplyApprovalLog.ACTION_APPROVE:
                return "审批通过";
            case SysApplyApprovalLog.ACTION_REJECT:
                return "审批驳回";
            case SysApplyApprovalLog.ACTION_CANCEL:
                return "撤销申请";
            case SysApplyApprovalLog.ACTION_EFFECT:
                return "生效落库";
            case SysApplyApprovalLog.ACTION_EXPIRE:
                return "到期回收";
            default:
                return action;
        }
    }

    private void validateRoles(List<Long> roleIds) {
        List<SysRole> roles = sysRoleMapper.selectBatchIds(roleIds);
        if (roles.size() != new LinkedHashSet<>(roleIds).size()) {
            throw new BusinessException(ErrorCode.ROLE_NOT_FOUND, "存在不存在的角色ID");
        }
        for (SysRole role : roles) {
            if (role.getStatus() == null || role.getStatus() != 1) {
                throw new BusinessException(ErrorCode.ROLE_DISABLED, "角色已停用：" + role.getRoleName());
            }
        }
    }

    private String joinIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return "";
        }
        return ids.stream().map(String::valueOf).collect(Collectors.joining(","));
    }

    private List<Long> parseIds(String csv) {
        if (csv == null || csv.trim().isEmpty()) {
            return new ArrayList<>();
        }
        Set<Long> ids = new LinkedHashSet<>();
        for (String part : Arrays.asList(csv.split(","))) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                ids.add(Long.parseLong(trimmed));
            } catch (NumberFormatException e) {
                log.warn("申请内容中存在非法ID，已忽略 | content={}", csv);
            }
        }
        return new ArrayList<>(ids);
    }

    private String joinRoleNames(List<Long> roleIds) {
        if (roleIds == null || roleIds.isEmpty()) {
            return "无";
        }
        List<SysRole> roles = sysRoleMapper.selectBatchIds(roleIds);
        return roles.stream().map(SysRole::getRoleName).collect(Collectors.joining("、"));
    }

    private String joinPermissionNames(List<Long> permissionIds) {
        if (permissionIds == null || permissionIds.isEmpty()) {
            return "清空全部权限";
        }
        List<SysPermission> perms = sysPermissionMapper.selectBatchIds(permissionIds);
        return perms.stream().map(SysPermission::getPermissionName).collect(Collectors.joining("、"));
    }

    private String trimToNull(String s) {
        return (s == null || s.trim().isEmpty()) ? null : s.trim();
    }

    private long nvl(Long v) {
        return v == null ? 0L : v;
    }
}
