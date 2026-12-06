package com.lab.cms.controller;

import com.lab.cms.annotation.OperLog;
import com.lab.cms.annotation.RequirePermission;
import com.lab.cms.base.BaseController;
import com.lab.cms.common.enums.OperType;
import com.lab.cms.common.result.PageResult;
import com.lab.cms.common.result.Result;
import com.lab.cms.dto.LogArchiveDTO;
import com.lab.cms.dto.LoginLogQueryDTO;
import com.lab.cms.dto.OperLogQueryDTO;
import com.lab.cms.service.LogArchiveService;
import com.lab.cms.service.LogService;
import com.lab.cms.vo.LogArchiveVO;
import com.lab.cms.vo.LogStatsVO;
import com.lab.cms.vo.LoginLogVO;
import com.lab.cms.vo.OperLogVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 日志查询、统计与归档接口。<b>共 4 个端点：3 读 + 1 写</b>。
 *
 * <h3>⚠️ 三个读接口没有任何 {@code @OperLog}，而且这是必须的</h3>
 * <p>三个查询端点都是 {@code GET}。项目有一条被 {@code ApiPermissionCoverageTest}
 * 钉住的规则：<b>写接口必须有 {@code @OperLog}，读接口必须没有</b>。
 * 在日志查询接口上记操作日志会形成一个自我放大的循环 ——
 * 每查一次日志就写一条日志，而这些新日志又会被下一次查询读到。
 * 用户只要刷新几次日志页，{@code sys_oper_log} 就会以"每次查询 +1 条"的速度增长，
 * 且增长的内容全是"有人查了日志"，真需要追责的写操作被彻底淹没。
 *
 * <h3>⚠️ 但归档接口<b>必须</b>记 {@code @OperLog}</h3>
 * <p>归档会 DELETE 主表。这是本项目里唯一一个"主动删日志"的接口，
 * 如果不留痕，就出现了"删日志这个动作本身没有日志"的荒诞局面 ——
 * 而这恰好是攻击者最想要的操作（清掉痕迹）。
 * <p>它不会触发自我放大循环：归档删的是 6 个月前的行，
 * 而"谁在什么时候归档了"这条日志的时间是<b>现在</b>，不在被删范围内。
 *
 * <h3>⚠️ 权限码 {@code log:view} 在库表里只授予了管理员</h3>
 * <p>{@code sql/init.sql} 的角色-权限绑定：
 * <pre>
 *   ROLE_AUTHOR(1) : article:view/create/update/submit/withdraw/delete + category:view
 *   ROLE_EDITOR(2) : 上面 + article:audit + category:manage
 *   ROLE_CHIEF (3) : 上面 + article:manage + article:publish + report:view
 *   ROLE_ADMIN (4) : 全部（含 log:view / log:archive）
 * </pre>
 * <p>所以用 {@code author / editor / chief} 调本类任一端点应得到
 * <b>403</b>（{@code PermissionAspect} 拦下），只有 {@code admin} 能查。
 * 这是刻意的：日志含 IP、请求参数、失败原因，是攻击者最想要的信息，
 * 不该对内容运营角色开放（对比：{@code report:view} 给了主编，因为报表只是聚合数字）。
 *
 * <h3>⚠️ 归档单独一个权限码，不复用 {@code log:view}</h3>
 * <p>查看和删除是两种完全不同的权力。共用权限码意味着"给某人开了日志查看，
 * 他就顺手能把日志归档掉"。{@code log:archive} 只绑给 {@code ROLE_ADMIN}。
 */
@RestController
@RequestMapping("/api/v1/logs")
public class LogController extends BaseController {

    @Autowired
    private LogService logService;

    @Autowired
    private LogArchiveService logArchiveService;

    /**
     * 操作日志分页检索。{@code GET /api/v1/logs/oper}，权限 {@code log:view}。
     *
     * <p>参数：{@code page / size / sortField / sortOrder} +
     * {@code module / operName / operType / status / beginTime / endTime}。
     * <ul>
     *   <li>{@code status} 是 <b>1 成功 / 0 失败</b>（{@code sys_oper_log} 口径）；</li>
     *   <li>时间区间打在 {@code oper_time}（业务时间）上，格式
     *       {@code yyyy-MM-dd HH:mm:ss}（空格分隔，项目全局唯一格式）；</li>
     *   <li>{@code beginTime > endTime} → <b>400</b>，不静默返回空列表。</li>
     * </ul>
     *
     * <p>⚠️ 出参里 {@code requestParam} / {@code responseResult} 被截断到 200 字符
     * （库里最多 2000），{@code userAgent} 截到 120（库里 500）——
     * 保证分页接口的响应大小可控。完整内容可直接查库。
     */
    @GetMapping("/oper")
    @RequirePermission("log:view")
    public Result<PageResult<OperLogVO>> pageOperLogs(OperLogQueryDTO query) {
        return Result.success(logService.pageOperLogs(query));
    }

    /**
     * 登录日志分页检索。{@code GET /api/v1/logs/login}，权限 {@code log:view}。
     *
     * <p>参数：{@code page / size / sortField / sortOrder} +
     * {@code username / loginStatus / beginTime / endTime}。
     *
     * <h3>⚠️ {@code loginStatus} 是 <b>1 成功 / 2 失败</b>，与上面那个接口不同</h3>
     * <p>很多项目会在这里踩坑：把"失败"写成 0（沿用 {@code sys_oper_log} 的口径），
     * 结果是<b>永远查不到失败记录、失败率永远是 0%</b> ——
     * 接口 200、returns 正常，只是数据是错的，值班时最难发现。
     * 本项目在 {@code SysLoginLog} 实体、{@code LoginLogQueryDTO}、
     * {@code LogServiceImpl} 的常量区各写了一遍这个差异。
     *
     * <h3>为什么失败记录也要能查</h3>
     * <p>{@code sys_login_log} 对登录失败<b>也落库</b>（{@code login_status = 2}），
     * 且记录了当时输入的用户名。这是"连续登录失败 ⇒ 账号可能正被爆破"的
     * 唯一数据来源。按"用户名 + 时间区间"查一次失败记录，
     * 就能看出爆破是否在发生（命中的是 {@code idx_status_time} 索引）。
     */
    @GetMapping("/login")
    @RequirePermission("log:view")
    public Result<PageResult<LoginLogVO>> pageLoginLogs(LoginLogQueryDTO query) {
        return Result.success(logService.pageLoginLogs(query));
    }

    /**
     * 日志统计概览。{@code GET /api/v1/logs/stats}，权限 {@code log:view}。
     *
     * <p>参数：{@code recentDays}（走势窗口天数，可选，默认 7，区间 {@code [1, 90]}，
     * 越界会<b>归一到默认值</b>而不是报 400 —— 它是展示参数，不是业务条件）。
     *
     * <p>返回：操作/登录日志的成功失败分布、登录失败率（百分比两位小数）、
     * 操作量 Top 10 模块、最近 N 天的登录走势。
     *
     * <p>⚠️ 一次请求共 <b>4 条查询</b>，条数固定、不随数据量变化：
     * 2 条 {@code GROUP BY status} + 1 条模块 Top N + 1 条按天走势。
     * 没有用"各状态分别 {@code COUNT(*)}"的写法，因为那会让
     * "成功数 + 失败数"来自不同时刻的读，并发写入时可能大于总数。
     */
    @GetMapping("/stats")
    @RequirePermission("log:view")
    public Result<LogStatsVO> stats(@RequestParam(name = "recentDays", required = false) Integer recentDays) {
        return Result.success(logService.stats(recentDays));
    }

    /**
     * 手动触发日志归档。{@code POST /api/v1/logs/archive}，权限 {@code log:archive}。
     *
     * <p>请求体可选：{@code {"keepMonths": 6, "maxRows": 10000}}，
     * 两个字段都不传就走默认（保留 6 个月、上限 1 万条）。
     *
     * <h3>为什么归档要有手动入口</h3>
     * <p>定时任务每月 1 日凌晨 2 点跑。这意味着：
     * <ul>
     *   <li>它<b>没法验收</b>—— 演示时等不到下个月 1 号；</li>
     *   <li>它<b>没法补跑</b>—— 某个月服务器没开机，那个月的日志就压着，
     *       而运维不可能"等到下个月"；</li>
     *   <li>它<b>没法演练</b>—— 谁也不敢确定这条 SQL 在真实数据量下跑多久，
     *       直到它第一次真跑。</li>
     * </ul>
     * <p>所以定时任务和手动入口共用同一个 {@code LogArchiveService}，
     * 区别只在 {@code maxRows}（定时任务给 50 万，手动给 1 万）。
     *
     * <h3>⚠️ 三道闸都在 service 里，这个端点不做任何判断</h3>
     * <p>{@code keepMonths} 越界 → 400；待归档量超 {@code maxRows} → 409 且一行不动。
     * 换句话说：<b>这个接口返回 200 才代表真的删了数据</b>，
     * 返回 4xx 时数据库一个字都没变。
     *
     * <h3>⚠️ 出参里 {@code moved} 与 {@code deleted} 一般不相等</h3>
     * <p>差值 = "数完待归档量之后、真正搬之前，被规则引擎判成告警的那几行"。
     * 它们进了历史表但因状态不再是 0/1/4 而没被删，主表也留一份。
     * 是重复不是丢失。
     */
    @PostMapping("/archive")
    @RequirePermission("log:archive")
    @OperLog(module = "日志管理", type = OperType.ARCHIVE, desc = "手动触发日志归档")
    public Result<LogArchiveVO> archive(@RequestBody(required = false) LogArchiveDTO dto) {
        LogArchiveDTO params = (dto == null) ? new LogArchiveDTO() : dto;
        return Result.success(logArchiveService.archive(params.getKeepMonths(), params.getMaxRows()));
    }
}
