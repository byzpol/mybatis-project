package com.lab.cms.service;

import com.lab.cms.common.enums.OperType;
import com.lab.cms.entity.SysOperLog;
import com.lab.cms.mapper.SysOperLogMapper;
import com.lab.cms.vo.OperLogVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 审计告警的查询、认领、闭环。
 *
 * <h3>一、认领和闭环为什么不用锁</h3>
 * <p>两个动作都是"<b>带前置条件的状态推进</b>"：
 * <pre>
 *   认领：UPDATE ... SET log_state = 3 WHERE id = ? AND log_state = 2
 *   闭环：UPDATE ... SET log_state = 4 WHERE id = ? AND log_state = 3
 * </pre>
 * <p>两个人同时点"认领"，数据库最终只有一个 {@code UPDATE} 影响 1 行，另一个影响 0 行 →
 * 返回 409。这比抢分布式锁简单，也没有死锁风险。
 * <p><b>不要</b>写成"先 select 查状态，再 if 判断，再 update" ——
 * 那是"检查后使用"竞态，两个人可能都读到 2，都去更新。
 *
 * <h3>二、出参必须脱敏，且这不是可选项</h3>
 * <p>告警列表的典型场景是"登录接口被爆破"，这些日志的 {@code req_param} 里
 * 直接就是 {@code {"username":"admin","password":"123456"}}。
 * 审计员能看到告警是必要的，<b>能顺便看到所有人的明文密码不是</b>。
 * <p>脱敏放在服务层而不是 VO 层：VO 是数据结构，不该承担"我出现在哪个接口"的知识；
 * 而将来如果导出告警到文件，也走同一个服务，脱敏不会漏。
 *
 * <h3>三、为什么不直接返回 {@code SysOperLog} 实体</h3>
 * <p>实体带 {@code deleted}（有 {@code @JsonIgnore} 兜底）和
 * {@code req_param} 全量。列表一屏 50 条 × 2000 字符最坏 100KB，
 * 而列表上根本不显示完整参数。统一走 {@link OperLogVO} 截断到 200 字符。
 */
@Service
public class OperLogAuditService {

    private static final Logger log = LoggerFactory.getLogger(OperLogAuditService.class);

    /** 列表出参里 req_param 的截断长度。 */
    private static final int TRUNCATE_LEN = 200;

    /**
     * 需要脱敏的 JSON key。
     *
     * <p>为什么不接一个 JSON 库把对象解析后再序列化：
     * {@code req_param} 是切面截下来的**原始字符串**，可能本来就被截断过（不是合法 JSON），
     * 解析会失败。正则替换对"残缺 JSON"同样有效，而且不引入依赖。
     */
    private static final Pattern SECRET_PATTERN = Pattern.compile(
            "(\"(?:password|oldPassword|newPassword|confirmPassword|token|secret)\"\\s*:\\s*)\"[^\"]*\"",
            Pattern.CASE_INSENSITIVE);

    @Autowired
    private SysOperLogMapper operLogMapper;

    /**
     * 告警列表。
     *
     * @param state 最低状态，默认 2（已告警）；传 3 只看"审计中"，传 2 看全部未闭环
     * @param level 最低告警等级，{@code null} 不限
     * @param limit 条数，上限 200（防止一次拉全表）
     */
    public List<OperLogVO> listAlerts(Integer state, Integer level, Integer limit) {
        int safeState = state == null ? 2 : Math.max(state, 2);
        int safeLimit = limit == null ? 50 : Math.min(Math.max(limit, 1), 200);
        List<SysOperLog> rows = operLogMapper.selectAlerts(safeState, level, safeLimit);
        if (rows == null || rows.isEmpty()) {
            return Collections.emptyList();
        }
        List<OperLogVO> result = new ArrayList<>(rows.size());
        for (SysOperLog row : rows) {
            result.add(toVO(row));
        }
        return result;
    }

    /**
     * 认领告警（2 → 3）。
     *
     * @return {@code true} 认领成功；{@code false} 表示已被别人认领或状态不允许
     */
    @Transactional(rollbackFor = Exception.class)
    public boolean claim(Long alertId, Long auditorId) {
        if (alertId == null || auditorId == null) {
            return false;
        }
        int rows = operLogMapper.claim(alertId, auditorId);
        if (rows > 0) {
            log.info("告警已认领 alertId={} auditorId={}", alertId, auditorId);
        }
        return rows > 0;
    }

    /**
     * 闭环（3 → 4），写入审计结论。
     *
     * @return {@code true} 成功；{@code false} 表示尚未认领或已闭环
     */
    @Transactional(rollbackFor = Exception.class)
    public boolean close(Long alertId, Long auditorId, String auditResult) {
        if (alertId == null || auditorId == null
                || auditResult == null || auditResult.trim().isEmpty()) {
            return false;
        }
        int rows = operLogMapper.close(alertId, auditorId, auditResult.trim());
        if (rows > 0) {
            log.info("告警已闭环 alertId={} auditorId={}", alertId, auditorId);
        }
        return rows > 0;
    }

    // ==================== 私有 ====================

    private OperLogVO toVO(SysOperLog e) {
        OperLogVO vo = new OperLogVO();
        vo.setId(e.getId());
        vo.setModule(e.getModule());
        vo.setOperType(e.getAction());
        vo.setOperTypeDesc(descOf(e.getAction()));
        vo.setOperDesc(e.getOperDesc());
        vo.setRequestMethod(e.getRequestMethod());
        vo.setRequestUrl(e.getRequestUri());
        vo.setRequestParam(desensitize(truncate(e.getReqParam())));
        vo.setResponseResult(truncate(e.getResponseResult()));
        vo.setOperId(e.getUserId());
        vo.setOperName(e.getUserName());
        vo.setOperIp(e.getClientIp());
        vo.setCostTime(e.getCostMs());
        vo.setStatus(e.getResultStatus());
        vo.setStatusDesc(Integer.valueOf(1).equals(e.getResultStatus()) ? "成功" : "失败");
        vo.setErrorMsg(e.getErrorMsg());
        vo.setOperTime(e.getCreateTime());
        vo.setTraceId(e.getTraceId());
        vo.setLogState(e.getLogState());
        vo.setLogStateDesc(stateDescOf(e.getLogState()));
        vo.setRuleCode(e.getRuleCode());
        vo.setAlertLevel(e.getAlertLevel());
        vo.setAuditorId(e.getAuditorId());
        vo.setAuditResult(e.getAuditResult());
        vo.setCloseTime(e.getCloseTime());
        return vo;
    }

    private String truncate(String s) {
        if (s == null) {
            return null;
        }
        return s.length() <= TRUNCATE_LEN ? s : s.substring(0, TRUNCATE_LEN) + "...";
    }

    /** 把 {@code "password":"xxx"} 换成 {@code "password":"***"}。 */
    private String desensitize(String s) {
        if (s == null || s.isEmpty()) {
            return s;
        }
        return SECRET_PATTERN.matcher(s).replaceAll("$1\"***\"");
    }

    private String descOf(String action) {
        if (action == null) {
            return null;
        }
        for (OperType t : OperType.values()) {
            if (t.name().equals(action)) {
                return t.getDescription();
            }
        }
        return action;
    }

    private String stateDescOf(Integer state) {
        if (state == null) {
            return null;
        }
        switch (state) {
            case 0:
                return "已采集";
            case 1:
                return "已匹配";
            case 2:
                return "已告警";
            case 3:
                return "审计中";
            case 4:
                return "已闭环";
            default:
                return "未知";
        }
    }
}
