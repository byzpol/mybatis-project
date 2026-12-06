package com.lab.cms.controller;

import com.lab.cms.annotation.OperLog;
import com.lab.cms.annotation.RequirePermission;
import com.lab.cms.base.BaseController;
import com.lab.cms.common.enums.OperType;
import com.lab.cms.common.result.Result;
import com.lab.cms.dto.AuditClaimDTO;
import com.lab.cms.dto.AuditCloseDTO;
import com.lab.cms.service.AuditRuleEngine;
import com.lab.cms.service.OperLogAuditService;
import com.lab.cms.vo.OperLogVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.util.List;

/**
 * 审计与告警接口。
 *
 * <p>来源：D 的 {@code com.cms.audit.AuditController}。
 *
 * <h2>⚠️ 路径从 {@code /api/audit} 改成 {@code /api/v1/audit}</h2>
 * <p>D 的前缀漏了版本段。本工程 15 个 Controller 全部是 {@code /api/v1/xxx}，
 * 前端 axios 的 baseURL 直接拼到 {@code /api/v1} —— 漏一个版本段，
 * 这个模块的所有请求都会 404，而且前端会以为"后端没实现"。
 *
 * <h2>⚠️ 三个端点全部要求 {@code audit:handle}</h2>
 * <p>D 原来一个权限注解都没有，等于<b>任何登录用户都能查看全站告警</b>
 * —— 告警里带着别人的请求参数（已脱敏，但仍含 URL、IP、模块、操作人）。
 * <p>为什么三个都用同一个权限码而不是拆成 {@code audit:view} / {@code audit:handle}：
 * 全库 53 个权限码已冻结，新增一个就要在 4 个角色上重新授权。
 * 而"能看告警"和"能处置告警"在本系统里是同一批人（主编、管理员），
 * 拆开只是多一份维护成本。这是 D-05 的落地方式。
 *
 * <h2>⚠️ 认领/闭环失败返回 409，不是 400</h2>
 * <p>两者语义不同：
 * <ul>
 *   <li><b>400</b>：请求本身有问题（没传 alertId、结论为空）；</li>
 *   <li><b>409</b>：请求合法，但<b>目标对象当前状态不允许</b>
 *       （已被别人认领、尚未认领就闭环、已闭环）。</li>
 * </ul>
 * <p>前端据此决定提示语："请检查输入" vs "这条告警已被处理，刷新看看"。
 * 混成一个码，用户只会看到"操作失败"。
 *
 * <h2>为什么查询不加 {@code @OperLog}，写操作加</h2>
 * <p>与 {@code ArticleController}、{@code CategoryAuditController} 口径一致：
 * 审计员一天刷十几次告警列表，每次都写一条日志，会把真正的处置动作淹掉。
 */
@RestController
@RequestMapping("/api/v1/audit")
public class AuditController extends BaseController {

    private final OperLogAuditService operLogAuditService;

    private final AuditRuleEngine auditRuleEngine;

    public AuditController(OperLogAuditService operLogAuditService,
                           AuditRuleEngine auditRuleEngine) {
        this.operLogAuditService = operLogAuditService;
        this.auditRuleEngine = auditRuleEngine;
    }

    /**
     * 手工扫一遍待判定日志，返回处理条数。
     *
     * <h3>为什么需要一个手工触发端点</h3>
     * <p>定时任务是"每 5 分钟"：<b>刚发生的告警最多要等 5 分钟才出现</b>。
     * 这在三个场景下不可接受：
     * <ol>
     *   <li>演示/答辩：讲完一个越权操作要等 5 分钟才能看到告警；</li>
     *   <li>排查：怀疑规则没生效时无法立刻验证；</li>
     *   <li>补扫：定时任务因为重启错过一轮时只能干等。</li>
     * </ol>
     *
     * <h3>为什么它不受 {@code audit.scheduler.enabled} 控制</h3>
     * <p>那个开关的含义是"别自动跑"，不是"禁用审计功能"。
     * 让手工触发也被它挡住，就变成"关掉自动扫描 = 完全不能用审计"，
     * 这个耦合没有道理。
     */
    @PostMapping("/scan")
    @RequirePermission("audit:handle")
    @OperLog(module = "审计中心", type = OperType.OTHER, desc = "手工扫描待判定日志")
    public Result<Integer> scan() {
        return Result.success(auditRuleEngine.scanOnce());
    }

    /**
     * 告警列表。
     *
     * @param state 最低状态：2 已告警（默认，含 3 审计中、4 已闭环）/ 3 只看审计中 / 4 只看已闭环
     * @param level 最低告警等级：1 低 / 2 中 / 3 高；不传则不限
     * @param limit 条数，默认 50，上限 200
     */
    @GetMapping("/alert")
    @RequirePermission("audit:handle")
    public Result<List<OperLogVO>> alert(
            @RequestParam(required = false, defaultValue = "2") Integer state,
            @RequestParam(required = false) Integer level,
            @RequestParam(required = false, defaultValue = "50") Integer limit) {
        return Result.success(operLogAuditService.listAlerts(state, level, limit));
    }

    /** 认领告警：2（已告警）→ 3（审计中）。 */
    @PostMapping("/claim")
    @RequirePermission("audit:handle")
    @OperLog(module = "审计中心", type = OperType.UPDATE, desc = "认领审计告警")
    public Result<Void> claim(@Valid @RequestBody AuditClaimDTO dto) {
        // requireCurrentUserId 在无登录态时抛 BusinessException(401)，
        // 由全局异常处理器统一兜住 —— 比此处判 null 再返回更不容易漏
        boolean ok = operLogAuditService.claim(dto.getAlertId(), requireCurrentUserId());
        return ok ? Result.success() : Result.fail(409, "该告警已被认领或状态不允许认领");
    }

    /** 闭环：3（审计中）→ 4（已闭环），写入审计结论。 */
    @PostMapping("/handle")
    @RequirePermission("audit:handle")
    @OperLog(module = "审计中心", type = OperType.AUDIT, desc = "闭环审计告警")
    public Result<Void> handle(@Valid @RequestBody AuditCloseDTO dto) {
        boolean ok = operLogAuditService.close(
                dto.getAlertId(), requireCurrentUserId(), dto.getAuditResult());
        return ok ? Result.success() : Result.fail(409, "该告警尚未认领或已闭环");
    }
}
