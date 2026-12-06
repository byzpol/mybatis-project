package com.lab.cms.service;

import com.lab.cms.vo.ReportOverviewVO;
import com.lab.cms.vo.ReportTypeVO;

import java.util.List;

/**
 * 统计报表服务。
 *
 * <h2>⚠️ 合并后的职责变化：从"存快照"变成"重算指标"</h2>
 * <p>合并前（A 的实现）本接口的写方法是 {@code saveSnapshot}：
 * 把一次统计结果序列化成 JSON 存进 {@code sys_report.result_json}，
 * 一行 = 一份历史报表。
 * <p>合并后 {@code sys_report} 是<b>指标-值</b>结构（见 {@code SysReport}），
 * 没有 {@code result_json} 这一列，也就没有"快照"这个对象了。
 * 写方法因此改成 {@link #recalculate}：<b>按维度把指标算一遍并写回</b>，
 * 同一四元组覆盖、不追加。
 *
 * <p>这不是改名，是语义换了一次：快照是"追加历史"，指标是"保持最新"。
 * 想留历史请靠 {@code stat_date} 分日 —— 每天一行四元组，
 * 天然就是一条时间序列，不需要多份 JSON。
 *
 * <h2>⚠️ 本接口为什么不继承 {@code BaseService}</h2>
 * <p>报表的"计算"跨 {@code cms_article} / {@code cms_article_audit_log} /
 * {@code sys_login_log} / {@code sys_oper_log} 四张表，
 * 只有"写指标"这一步落在 {@code sys_report} 上。
 * 为了用 {@code BaseService} 把接口绑到 {@code SysReport} 实体，
 * 会让"概览"与"维度清单"两个方法显得莫名其妙。
 *
 * <h2>⚠️ 三个方法的权限码</h2>
 * <ul>
 *   <li>{@link #listTypes()}、{@link #overview()}：{@code report:view}
 *       （库表授予主编与管理员）。</li>
 *   <li>{@link #recalculate}：同样 {@code report:view}。
 *       理由：重算只是"把此刻的数字固化下来"，不新增业务数据、不改任何文章状态，
 *       本质是一次带副作用的查询。{@code report:export}（导出文件）才是更高权限，
 *       归 D，本期未实现。</li>
 * </ul>
 */
public interface ReportService {

    /**
     * 支持的统计维度清单（供前端渲染下拉框）。
     *
     * <p>返回值里的 {@code implemented} 如实标注哪些维度有计算逻辑 ——
     * 前端据此把未实现的置灰，而不是让用户选完再收到 14001。
     */
    List<ReportTypeVO> listTypes();

    /** 实时统计概览（不落库，每次调用现算）。 */
    ReportOverviewVO overview();

    /**
     * 按维度重算指标并写回 {@code sys_report}（幂等，重复调用覆盖同一四元组）。
     *
     * @param statDim 统计维度：{@code content} / {@code audit} / {@code user} / {@code oper}；
     *                传 {@code null} 或空串表示<b>四个维度全算</b>。
     *                其它值 → {@code REPORT_TYPE_UNSUPPORTED(14001)}
     * @param operatorId 操作人 ID，写进 {@code create_by / update_by}；为 null → 401
     * @return 实际写入（含更新）的指标条数
     */
    int recalculate(String statDim, Long operatorId);
}
