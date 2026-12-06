package com.lab.cms.service;

import com.lab.cms.common.constant.LoginUser;
import com.lab.cms.common.enums.ApplyStatus;
import com.lab.cms.entity.SysApplyApproval;
import com.lab.cms.entity.SysApplyApprovalLog;
import com.lab.cms.entity.SysOperLog;
import com.lab.cms.entity.SysRole;
import com.lab.cms.entity.SysUser;
import com.lab.cms.entity.SysUserRole;
import com.lab.cms.mapper.SysApplyApprovalLogMapper;
import com.lab.cms.mapper.SysApplyApprovalMapper;
import com.lab.cms.mapper.SysRoleMapper;
import com.lab.cms.mapper.SysUserMapper;
import com.lab.cms.mapper.SysUserRoleMapper;
import com.lab.cms.vo.TemporaryGrantVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 临时授权的到期回收与查询。
 *
 * <h3>这是"临时授权"功能真正落地的地方</h3>
 * <p>发了带有效期的权限，如果没有人去收，它就等于永久权限 ——
 * 所以"到期自动回收"不是可选项，而是这个功能成立的<b>必要条件</b>。
 *
 * <h3>回收要做四件事（缺一不可）</h3>
 * <ol>
 *   <li><b>删授权</b>：物理删除 {@code sys_user_role} 行（关联表用物理删除的原因见该 Mapper 注释）；</li>
 *   <li><b>失效鉴权缓存</b>：否则缓存 TTL 内用户还能继续用这条权限；</li>
 *   <li><b>回写工单流水</b>：该授权若来自工单，在工单时间线上追加"到期自动回收"
 *       —— 这是"回收留痕"最直接的证据；</li>
 *   <li><b>写操作日志</b>：不是所有授权都有工单（管理员直通车就没有），
 *       操作日志是统一的兜底留痕。</li>
 * </ol>
 *
 * <h3>为什么用"定时扫描"而不是"延迟任务/队列"</h3>
 * <p>延迟任务（如 Redis ZSet 或 MQ 延迟消息）到期更精确，但需要一个外部组件；
 * 定时扫描只需一条索引（{@code idx_ur_end_time}）+ 一个周期任务，
 * 代价是回收时间最多晚一个扫描周期（默认 60 秒）。
 * 对"试用期权限"这类场景，晚一分钟完全可以接受。
 */
@Service
public class GrantExpireService {

    private static final Logger log = LoggerFactory.getLogger(GrantExpireService.class);

    /** 单次扫描上限：避免一次到期太多把事务拖长（分批回收） */
    private static final int BATCH_SIZE = 500;

    @Autowired
    private SysUserRoleMapper sysUserRoleMapper;

    @Autowired
    private SysRoleMapper sysRoleMapper;

    @Autowired
    private SysUserMapper sysUserMapper;

    @Autowired
    private SysApplyApprovalMapper sysApplyApprovalMapper;

    @Autowired
    private SysApplyApprovalLogMapper sysApplyApprovalLogMapper;

    @Autowired
    private PermissionCacheService permissionCacheService;

    @Autowired
    private OperLogService operLogService;

    @Autowired
    private TemporaryGrantPolicy temporaryGrantPolicy;

    /**
     * 扫描并回收所有已到期的临时授权。
     *
     * @return 本次回收的授权条数（0 表示没有到期的）
     */
    @Transactional(rollbackFor = Exception.class)
    public int expireDue() {
        LocalDateTime now = LocalDateTime.now();
        List<SysUserRole> expired = sysUserRoleMapper.selectExpired(now, BATCH_SIZE);
        if (expired == null || expired.isEmpty()) {
            return 0;
        }

        int count = 0;
        for (SysUserRole grant : expired) {
            count += revoke(grant, now, "到期自动回收", null);
        }
        log.info("临时授权到期回收 | 本次回收 {} 条 | 扫描时间={}", count, now);
        return count;
    }

    /**
     * 回收一条临时授权（也供"管理员提前回收"复用）。
     *
     * @param operator 操作人；为空表示系统（定时任务）
     * @return 1=回收成功，0=该记录已不存在（幂等）
     */
    @Transactional(rollbackFor = Exception.class)
    public int revoke(SysUserRole grant, LocalDateTime now, String reason, LoginUser operator) {
        if (grant == null || grant.getId() == null) {
            return 0;
        }
        // 物理删除：关联表的逻辑删除会撞 uk_user_role(user_id, role_id, deleted)
        int deleted = sysUserRoleMapper.deleteRowById(grant.getId());
        if (deleted == 0) {
            return 0;
        }

        // 失效鉴权缓存 —— 不失效的话，缓存 TTL（默认 5 分钟）内权限还在
        permissionCacheService.evict(grant.getUserId());

        String roleName = roleNameOf(grant.getRoleId());
        String userName = userNameOf(grant.getUserId());
        String detail = String.format("用户 %s 的角色「%s」已%s（到期时间 %s）",
                userName, roleName, reason, grant.getEndTime());

        // 回写工单时间线（有工单才写）
        if (grant.getApplyId() != null) {
            appendApplyLog(grant.getApplyId(), operator, detail);
        }
        // 操作日志兜底（没有工单的直通车授权也能留痕）
        recordOperLog(operator, detail, grant);
        log.info("回收临时授权 | userRoleId={} | userId={} | roleId={} | 原因={}",
                grant.getId(), grant.getUserId(), grant.getRoleId(), reason);
        return 1;
    }

    /**
     * 某个用户当前的临时授权清单（含剩余时长、是否已到期）。
     */
    public List<TemporaryGrantVO> listByUser(Long userId, boolean includeExpired) {
        LocalDateTime now = LocalDateTime.now();
        List<TemporaryGrantVO> list = sysUserRoleMapper.selectTemporaryByUserId(userId, now);
        for (TemporaryGrantVO vo : list) {
            vo.setExpired(temporaryGrantPolicy.isExpired(vo.getEndTime(), now));
            vo.setEffective(temporaryGrantPolicy.isEffective(vo.getStartTime(), now));
            vo.setRemainHours(vo.getEndTime() == null ? null
                    : Math.max(0L, Duration.between(now, vo.getEndTime()).toHours()));
        }
        if (includeExpired) {
            return list;
        }
        list.removeIf(vo -> Boolean.TRUE.equals(vo.getExpired()));
        return list;
    }

    /** 即将到期的授权（未来 N 小时内），供"续期提醒"用 */
    public List<TemporaryGrantVO> listExpiringSoon(int hours) {
        LocalDateTime now = LocalDateTime.now();
        return sysUserRoleMapper.selectExpiringBetween(now, now.plusHours(hours));
    }

    // ==================== 私有方法 ====================

    private String roleNameOf(Long roleId) {
        if (roleId == null) {
            return "未知角色";
        }
        SysRole role = sysRoleMapper.selectById(roleId);
        return role == null ? "角色#" + roleId : role.getRoleName();
    }

    private String userNameOf(Long userId) {
        if (userId == null) {
            return "未知用户";
        }
        SysUser user = sysUserMapper.selectById(userId);
        return user == null ? "用户#" + userId : user.getNickname();
    }

    /** 在来源工单上追加一条"到期回收"流水 */
    private void appendApplyLog(Long applyId, LoginUser operator, String detail) {
        SysApplyApproval apply = sysApplyApprovalMapper.selectById(applyId);
        if (apply == null) {
            return;
        }
        SysApplyApprovalLog entry = new SysApplyApprovalLog();
        entry.setApplyId(applyId);
        entry.setAction(SysApplyApprovalLog.ACTION_EXPIRE);
        entry.setOperatorId(operator == null ? null : operator.getUserId());
        entry.setOperatorName(operator == null ? "系统任务" : operator.getNickname());
        entry.setOpinion(detail);
        entry.setCreateTime(LocalDateTime.now());
        sysApplyApprovalLogMapper.insert(entry);
        log.debug("工单已回写到期回收流水 | applyId={} | status={}", applyId, apply.getStatus());
    }

    /** 写操作日志（模块"临时授权"，类型 OTHER） */
    private void recordOperLog(LoginUser operator, String detail, SysUserRole grant) {
        SysOperLog operLog = new SysOperLog();
        operLog.setModule("临时授权");
        // ⚠️ 列名从 oper_type 改成 action
        operLog.setAction("OTHER");
        operLog.setOperDesc(detail);
        // ⚠️ oper_id / oper_name / oper_ip → user_id / user_name / client_ip
        operLog.setUserId(operator == null ? null : operator.getUserId());
        operLog.setUserName(operator == null ? "系统任务" : operator.getNickname());
        // ⚠️ status → result_status（取值不变：1 成功）
        operLog.setResultStatus(1);
        // ⚠️ cost_time → cost_ms
        operLog.setCostMs(0L);
        // 系统任务没有真实请求路径，但该列 NOT NULL，给一个明确的占位（不是编造路径）
        operLog.setRequestUri("-");
        operLog.setRequestMethod("-");
        // ⚠️ req_param（原 request_param）
        operLog.setReqParam(String.format("{\"userRoleId\":%d,\"userId\":%d,\"roleId\":%d,\"endTime\":\"%s\"}",
                grant.getId(), grant.getUserId(), grant.getRoleId(), grant.getEndTime()));
        // ⚠️ 不再设 oper_time：该列已删除，create_time 就是操作时间
        // ⚠️ 必须显式写 logState=0：否则 D 的「WHERE log_state = 0」会漏掉系统任务产生的日志
        operLog.setLogState(com.lab.cms.common.enums.LogStateEnum.COLLECTED.getCode());
        operLog.setTraceId("sys-" + grant.getId());
        operLogService.record(operLog);
    }

    /** 供外部展示：当前工单状态的文案（占位，保持与 ApplyStatus 口径一致） */
    public static String statusText(Integer status) {
        ApplyStatus s = ApplyStatus.of(status);
        return s == null ? "未知" : s.getDesc();
    }
}
