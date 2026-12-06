package com.lab.cms.controller;

import com.lab.cms.annotation.OperLog;
import com.lab.cms.annotation.RequirePermission;
import com.lab.cms.base.BaseController;
import com.lab.cms.common.enums.OperType;
import com.lab.cms.common.result.Result;
import com.lab.cms.service.ReportService;
import com.lab.cms.vo.ReportOverviewVO;
import com.lab.cms.vo.ReportTypeVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 统计报表接口。<b>共 3 个端点</b>（2 个读 + 1 个写）。
 *
 * <h3>⚠️ 合并带来的端点变化：{@code /snapshot} 已废止，改为 {@code /recalc}</h3>
 * <p>合并前第三个端点是 {@code POST /reports/snapshot} ——
 * "把当前统计存成一份 JSON 快照"，对应 {@code sys_report.result_json} 列。
 * <p>合并后 {@code sys_report} 是指标-值结构，<b>没有 {@code result_json} 这一列</b>，
 * "快照"这个对象已经不存在了，端点随之改成
 * {@code POST /reports/recalc?dim=content} —— 按维度重算并覆盖指标。
 *
 * <p>⚠️ <b>没有保留 {@code /snapshot} 做兼容别名</b>：它的语义（追加一份历史）
 * 在指标结构下无法实现，留着只会让调用方以为"每调一次多一条"。
 * 前端本轮未写，改路径的成本为零；若等到前端写完再改，就是一次线上变更。
 *
 * <h3>⚠️ 为什么与 {@code LogController} 分开</h3>
 * <ul>
 *   <li><b>数据源不同</b>：日志统计读 {@code sys_oper_log} / {@code sys_login_log}；
 *       报表读 {@code cms_article} / {@code cms_article_audit_log} 等。
 *       合并会让"管日志的类依赖文章表"。</li>
 *   <li><b>权限码不同</b>：{@code log:view}（只管理员）vs {@code report:view}
 *       （主编 + 管理员）。合在一个类里就会出现"同一个类里两个方法要求不同权限"，
 *       而权限边界是需要在代码里一眼看清的东西。</li>
 * </ul>
 *
 * <h3>仍未实现：{@code GET /reports/export}</h3>
 * <p>库里有权限码 {@code report:export}（只授管理员），总纲把它列为 <b>D</b> 的新增端点。
 * 本类不实现 —— 导出要返回文件流，而项目有"Controller 必须返回 {@code Result} 包装体"
 * 的硬约束，两者需要专门设计（如返回带签名的下载 URL）。
 * 这是明确留下的缺口，不假装做了。
 */
@RestController
@RequestMapping("/api/v1/reports")
public class ReportController extends BaseController {

    @Autowired
    private ReportService reportService;

    /**
     * 支持的统计维度清单。{@code GET /api/v1/reports/types}，权限 {@code report:view}。
     *
     * <p>每项带 {@code dim}（原样回传给 {@code /recalc}）、{@code metricCodes}
     * （前端可据此动态渲染表格列）、{@code implemented}（未实现的置灰）。
     */
    @GetMapping("/types")
    @RequirePermission("report:view")
    public Result<List<ReportTypeVO>> listTypes() {
        return Result.success(reportService.listTypes());
    }

    /**
     * 实时统计概览。{@code GET /api/v1/reports/overview}，权限 {@code report:view}。
     *
     * <p>返回：文章总数 + 按状态分布（带中文）、分类总数 + 按分类分布、
     * 标签总数、文章标签关联总数、统计粒度、统计日期、生成时刻。
     *
     * <p>⚠️ 所有数字都是"<b>未被逻辑删除</b>的数据"口径，与列表接口一致。
     * <p>⚠️ <b>不落库</b>（每次调用实时算）。要固化成可按日切片的指标，请调 {@code /recalc}。
     */
    @GetMapping("/overview")
    @RequirePermission("report:view")
    public Result<ReportOverviewVO> overview() {
        return Result.success(reportService.overview());
    }

    /**
     * 按维度重算指标并写回 {@code sys_report}。{@code POST /api/v1/reports/recalc}，
     * 权限 {@code report:view}。
     *
     * <p>参数：{@code dim}（统计维度，可选）。
     * 支持 {@code content} / {@code audit} / {@code user} / {@code oper}；
     * <b>不传或传空表示四个维度全算</b>。其它值 → {@code REPORT_TYPE_UNSUPPORTED(14001)}。
     *
     * <h3>⚠️ 为什么是 {@code POST} 而不是 {@code PUT}</h3>
     * <p>虽然写入本身是幂等的（同一四元组覆盖），但它<b>有副作用</b>：
     * 会刷新 {@code metric_value} 与 {@code update_time}，把 {@code deleted} 复位。
     * {@code PUT} 在 HTTP 语义里表示"客户端提供完整资源表示"，而这里客户端
     * 只传了一个维度名、值由服务端算 —— 那不是 PUT 的语义，是"触发一次动作"。
     *
     * <h3>为什么参数走 query 而不是请求体</h3>
     * <p>只有一个标量参数，包一层 JSON 体反而让调用方多写
     * {@code -H 'Content-Type: application/json' -d '{"dim":"content"}'}。
     * 项目里 {@code POST /system/selftest/exception?mode=1} 也是同一个做法。
     *
     * <h3>⚠️ 本端点是写操作，必须记操作日志</h3>
     * <p>{@code @OperLog} 保留默认的参数记录 —— {@code dim} 很短，
     * 且"谁在什么时候重算了哪批指标"需要留档（调用过频说明有人在刷接口）。
     *
     * @param dim 统计维度，可空
     * @return 本次处理的指标条数
     */
    @PostMapping("/recalc")
    @RequirePermission("report:view")
    @OperLog(module = "报表管理", type = OperType.CREATE, desc = "重算统计指标")
    public Result<Integer> recalculate(@RequestParam(name = "dim", required = false) String dim) {
        int count = reportService.recalculate(dim, requireCurrentUserId());
        return Result.success("统计指标已重算", count);
    }
}
