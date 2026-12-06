package com.lab.cms.controller;

import com.lab.cms.annotation.OperLog;
import com.lab.cms.annotation.RepeatSubmit;
import com.lab.cms.annotation.RequirePermission;
import com.lab.cms.common.enums.OperType;
import com.lab.cms.common.result.PageResult;
import com.lab.cms.common.result.PageQuery;
import com.lab.cms.common.result.Result;
import com.lab.cms.entity.SysOperLog;
import com.lab.cms.service.ApplyService;
import com.lab.cms.service.DictService;
import com.lab.cms.service.GrantExpireService;
import com.lab.cms.service.LoginLogService;
import com.lab.cms.service.LoginAttemptService;
import com.lab.cms.service.OnlineUserRegistry;
import com.lab.cms.service.OperLogService;
import com.lab.cms.service.PermissionCacheService;
import com.lab.cms.vo.OnlineUserVO;
import com.lab.cms.vo.TemporaryGrantVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpSession;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 系统运维接口：健康检查、鉴权缓存、在线会话、登录锁定、操作日志。
 *
 * <h3>这组接口的共性是"管理员处理线上问题的地方"</h3>
 * <p>权限、缓存、会话、锁定都是"线上出问题时才想得起来"的东西。
 * 放同一个 Controller 是为了让运维动作集中、可审计（每个写方法都带 {@code @OperLog}）。
 */
@RestController
@RequestMapping("/api/v1/system")
public class SystemController {

    @Autowired
    private PermissionCacheService permissionCacheService;

    @Autowired
    private OperLogService operLogService;

    @Autowired
    private OnlineUserRegistry onlineUserRegistry;

    @Autowired
    private LoginAttemptService loginAttemptService;

    /** 临时授权到期回收 */
    @Autowired
    private GrantExpireService grantExpireService;

    /** 登录日志（认证审计） */
    @Autowired
    private LoginLogService loginLogService;

    /** 码值字典 */
    @Autowired
    private DictService dictService;

    /** 工单（续期入口复用提交链路） */
    @Autowired
    private ApplyService applyService;

    /**
     * 健康检查（免登录）。
     * <p>不查库：探活接口如果依赖数据库，数据库一抖就会把整个应用判定为"挂了"，
     * 反而看不出"应用在跑、只是库不通"这个更有用的信息。
     */
    @GetMapping("/health")
    public Result<Map<String, Object>> health() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("appName", "cms-memberC");
        data.put("status", "UP");
        data.put("javaVersion", System.getProperty("java.version"));
        data.put("serverTime", LocalDateTime.now());
        data.put("jvmMaxMemoryMb", Runtime.getRuntime().maxMemory() / 1024 / 1024);
        data.put("availableProcessors", Runtime.getRuntime().availableProcessors());
        data.put("onlineSessions", onlineUserRegistry.size());
        return Result.success("服务运行正常", data);
    }

    /** 查看鉴权缓存状态（命中率、TTL、已缓存的用户） */
    @GetMapping("/cache/permissions")
    @RequirePermission("system:cache:manage")
    public Result<Map<String, Object>> cacheStats() {
        return Result.success(permissionCacheService.stats());
    }

    /**
     * 清空鉴权缓存。
     * <p>使用场景：直接在数据库里改了权限（绕过接口），缓存不会自动感知 ——
     * 调这个接口一次性清掉，或者重启应用。
     */
    @DeleteMapping("/cache/permissions")
    @RequirePermission("system:cache:manage")
    @OperLog(module = "系统运维", type = OperType.DELETE, desc = "清空鉴权缓存")
    public Result<Integer> clearCache() {
        int cleared = permissionCacheService.evictAll();
        return Result.success("已清空鉴权缓存，共清理 " + cleared + " 条", cleared);
    }

    /**
     * 在线用户列表。
     *
     * <p>{@code current=true} 的那条是调用者自己 —— 前端据此禁用"踢自己"的按钮
     * （否则管理员一手抖把自己踢下线，演示现场很难看）。
     */
    @GetMapping("/online-users")
    @RequirePermission("system:online:list")
    public Result<List<OnlineUserVO>> onlineUsers(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        String currentSessionId = session == null ? null : session.getId();
        return Result.success(onlineUserRegistry.list(currentSessionId));
    }

    /** 强制下线（按 sessionId 踢单个会话） */
    @DeleteMapping("/online-users/{sessionId}")
    @RequirePermission("system:online:kick")
    @OperLog(module = "系统运维", type = OperType.DELETE, desc = "强制下线在线会话")
    public Result<Boolean> kick(@PathVariable("sessionId") String sessionId) {
        boolean kicked = onlineUserRegistry.kick(sessionId);
        if (!kicked) {
            // 会话可能已经自己退出：返回成功语义但说明情况，避免前端误以为操作失败
            return Result.success("该会话已不在线", false);
        }
        return Result.success("已强制下线", true);
    }

    /** 登录锁定策略与当前被锁账号（运维排查"用户说登不上"用） */
    @GetMapping("/login-locks")
    @RequirePermission("system:loginlock:manage")
    public Result<Map<String, Object>> loginLocks() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("policy", loginAttemptService.policy());
        data.put("lockedAccounts", loginAttemptService.lockedAccounts());
        return Result.success(data);
    }

    /** 手动解锁某个账号（用户被锁 15 分钟时，运维不必干等） */
    @DeleteMapping("/login-locks/{username}")
    @RequirePermission("system:loginlock:manage")
    @OperLog(module = "系统运维", type = OperType.UPDATE, desc = "手动解锁登录账号")
    public Result<Boolean> unlock(@PathVariable("username") String username) {
        boolean wasLocked = loginAttemptService.unlock(username);
        return Result.success(wasLocked ? "已解锁账号 " + username : "该账号当前未被锁定", wasLocked);
    }

    /**
     * 手动触发一次"临时授权到期回收"。
     *
     * <p>用途有两个：① 定时任务默认 60 秒一轮，运维想立刻生效时可以手动推一把；
     * ② 演示/自测时不必干等定时器。
     */
    @PostMapping("/grants/expire")
    @RequirePermission("system:grant:manage")
    @RepeatSubmit(interval = 1000)
    @OperLog(module = "临时授权", type = OperType.UPDATE, desc = "手动触发到期回收")
    public Result<Integer> expireGrants() {
        int count = grantExpireService.expireDue();
        return Result.success("本次回收 " + count + " 条到期授权", count);
    }

    /** 即将到期的临时授权（默认 72 小时内，供续期提醒） */
    @GetMapping("/grants/expiring")
    @RequirePermission("system:grant:manage")
    public Result<List<TemporaryGrantVO>> expiringGrants(
            @RequestParam(value = "hours", required = false, defaultValue = "72") Integer hours) {
        return Result.success(grantExpireService.listExpiringSoon(hours == null ? 72 : hours));
    }
    // ==================== 登录审计（等保要求：成功与失败都要留痕）====================

    /** 登录日志分页（按用户名前缀 / 结果 / 时间范围筛选） */
    @GetMapping("/login-logs")
    @RequirePermission("system:log:list")
    public Result<PageResult<com.lab.cms.entity.SysLoginLog>> loginLogs(
            PageQuery query,
            @RequestParam(value = "username", required = false) String username,
            @RequestParam(value = "loginStatus", required = false) Integer loginStatus,
            @RequestParam(value = "beginTime", required = false)
            @org.springframework.format.annotation.DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
            java.time.LocalDateTime beginTime,
            @RequestParam(value = "endTime", required = false)
            @org.springframework.format.annotation.DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
            java.time.LocalDateTime endTime) {
        return Result.success(loginLogService.page(query, username, loginStatus, beginTime, endTime));
    }

    /** 最近登录记录（运维面板用，默认 10 条） */
    @GetMapping("/login-logs/recent")
    @RequirePermission("system:log:list")
    public Result<java.util.List<com.lab.cms.entity.SysLoginLog>> recentLoginLogs(
            @RequestParam(value = "limit", required = false, defaultValue = "10") Integer limit) {
        return Result.success(loginLogService.recent(limit == null ? 10 : limit));
    }

    // ==================== 字典（前端下拉框 / 状态标签的唯一来源）====================

    /**
     * 全部码值字典。
     * <p>只要求登录态、不额外要权限点：前端渲染菜单、下拉框、状态标签都要用，
     * 给它单独设一个权限点只会让"能看到页面但下拉框是空的"变成新的故障。
     */
    @GetMapping("/dicts")
    public Result<java.util.Map<String, java.util.List<java.util.Map<String, Object>>>> dicts() {
        return Result.success(dictService.all());
    }

    // ==================== 操作日志导出（条件与列表一致）====================

    /** 导出操作日志 CSV（时间范围左闭右开，最多 10000 行） */
    @GetMapping("/oper-logs/export")
    @RequirePermission("system:log:list")
    @OperLog(module = "系统运维", type = OperType.EXPORT, desc = "导出操作日志")
    public ResponseEntity<byte[]> exportOperLogs(
            @RequestParam(value = "module", required = false) String module,
            @RequestParam(value = "operName", required = false) String operName,
            @RequestParam(value = "beginTime", required = false)
            @org.springframework.format.annotation.DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
            java.time.LocalDateTime beginTime,
            @RequestParam(value = "endTime", required = false)
            @org.springframework.format.annotation.DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
            java.time.LocalDateTime endTime) {
        byte[] csv = operLogService.exportCsv(module, operName, beginTime, endTime, 10000);
        String fileName = "oper-logs-" + java.time.LocalDate.now() + ".csv";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + fileName + "\"; filename*=UTF-8''"
                                + com.lab.cms.util.CsvUtil.encodeFileName(fileName))
                .contentType(new MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8))
                .body(csv);
    }

    // ==================== 临时授权续期 ====================

    /**
     * 临时授权续期入口（生成一张新的临时授权工单，仍需审批）。
     * <p>值班人员通常在这里"给快到期的人续一周"，因此单独放在运维口更顺手。
     */
    @PostMapping("/grants/{userRoleId}/renew")
    @RequirePermission("system:apply:submit")
    @RepeatSubmit
    @OperLog(module = "临时授权", type = OperType.UPDATE, desc = "提交临时授权续期")
    public Result<String> renewGrant(@PathVariable("userRoleId") Long userRoleId,
                                     @RequestParam(value = "days", required = false, defaultValue = "7") Integer days) {
        return Result.success("续期申请已提交", applyService.renewTemporaryGrant(userRoleId, days));
    }

    /** 操作日志分页（审计视图） */
    @GetMapping("/oper-logs")
    @RequirePermission("system:log:list")
    public Result<PageResult<SysOperLog>> operLogs(
            PageQuery query,
            @RequestParam(value = "module", required = false) String module,
            @RequestParam(value = "operName", required = false) String operName,
            @RequestParam(value = "beginTime", required = false)
            @org.springframework.format.annotation.DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
            java.time.LocalDateTime beginTime,
            @RequestParam(value = "endTime", required = false)
            @org.springframework.format.annotation.DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
            java.time.LocalDateTime endTime) {
        return Result.success(operLogService.page(query, module, operName, beginTime, endTime));
    }
    // ========================================================================
    // 主工程 S05/S06 的主干自测端点（合并后原样保留）
    //   别人的冒烟清单、《S05-联调实测记录》和自测脚本都还在打这几个路径，
    //   删掉会让他们的文档与脚本对不上号。
    // ========================================================================

    /**
     * 触发一次写操作，用于验证操作日志切面写表。
     */
    @PostMapping("/selftest/operlog")
    @OperLog(module = "系统自测", type = OperType.OTHER, desc = "验证操作日志切面写表")
    public Result<String> selfTestOperLog(
            @com.lab.cms.annotation.CurrentUser com.lab.cms.common.constant.LoginUser user) {
        return Result.success("已触发一次带 @OperLog 的写操作，请查 sys_oper_log 表最后一条记录");
    }

    /**
     * 验证权限切面（垂直越权拦截）。
     *
     * <p>⚠️ 权限码从主工程原来的 {@code role:manage} 改成成员C 权限域的
     * {@code system:role:grant}：两套权限码在合并后并存，这个接口要的是
     * "只有管理员才有的那个码"，用 {@code system:role:grant} 同样能演示
     * admin 通过、chief / editor / author 403。
     */
    @PostMapping("/selftest/permission")
    @RequirePermission("system:role:grant")
    @OperLog(module = "系统自测", type = OperType.OTHER, desc = "验证权限切面（需 system:role:grant）")
    public Result<String> selfTestPermission(
            @com.lab.cms.annotation.CurrentUser com.lab.cms.common.constant.LoginUser user) {
        return Result.success("权限校验通过：你有 system:role:grant 权限");
    }

    /**
     * 触发一次业务异常，用于验证全局异常处理器。
     */
    @PostMapping("/selftest/exception")
    @OperLog(module = "系统自测", type = OperType.OTHER, desc = "验证全局异常处理器")
    public Result<String> selfTestException(Integer mode) {
        int m = (mode == null) ? 0 : mode;
        switch (m) {
            case 1:
                throw new com.lab.cms.common.exception.BusinessException(
                        com.lab.cms.common.exception.ErrorCode.ARTICLE_NOT_FOUND);
            case 2:
                throw new com.lab.cms.common.exception.BusinessException(
                        com.lab.cms.common.exception.ErrorCode.ARTICLE_STATUS_ILLEGAL,
                        "文章当前状态为「已发布」，不允许提交初审");
            case 3:
                throw new IllegalStateException("这是故意抛出的系统异常，用于验证兜底处理器不泄漏堆栈");
            default:
                return Result.success("未触发异常（mode=0）");
        }
    }
}