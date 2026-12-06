package com.lab.cms.vo;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 统计维度元数据 VO。
 *
 * <h3>这个接口存在的意义：把"字符串魔数"变成可枚举的数据</h3>
 * <p>{@code sys_report.stat_dim} 存的是小写字符串（{@code content} / {@code audit} /
 * {@code user} / {@code oper}）。前端要做一个下拉框让用户选维度 ——
 * 如果这个映射只活在后端代码里，前端就得自己抄一份，
 * 然后后端加了一个维度、前端下拉框里没有，用户永远用不到。
 *
 * <p>所以把维度清单做成只读接口，前端渲染下拉框：
 * <b>后端支持几个维度，前端就显示几个</b>，不需要发版对齐。
 * {@code metricCodes} 一并返回，前端能据此把表格列也动态渲染出来，
 * 不必硬编码 {@code article_publish_cnt} 这类指标码。
 *
 * <h3>⚠️ 字段名从 {@code type} 改成 {@code dim}，是刻意的</h3>
 * <p>合并前这里是 {@code Integer type}（1/2/3/4/9，对应
 * {@code sys_report.report_type}）。合并后那一列已经不存在，
 * 照抄旧字段名会让调用方以为还能传数字。
 * 现在 {@code dim} 就是 {@code stat_dim} 的原值，<b>与库表一字不差</b> ——
 * 前端拿到的字符串可以直接回传给 {@code POST /reports/recalc?dim=...}，
 * 中间不需要任何映射表。
 *
 * <h3>⚠️ 为什么"支持的维度"与"已实现的维度"要分开说</h3>
 * <p>维度清单里有的项可能暂时没有计算逻辑（比如需要外部数据源的）。
 * {@link #implemented} 就是用来表达这个差异的 ——
 * 把"定义了但没实现"显式暴露，而不是在接口清单里假装都有。
 */
@Data
public class ReportTypeVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 统计维度码（对应 {@code sys_report.stat_dim} 原值，小写）。 */
    private String dim;

    /** 维度中文名。 */
    private String name;

    /** 该维度的统计口径说明（给运营看，不是给程序看）。 */
    private String description;

    /** 该维度包含的指标码清单，顺序即建议的展示顺序。 */
    private List<String> metricCodes;

    /** 后端当前是否已实现该维度的计算逻辑。 */
    private Boolean implemented;
}
