package com.lab.cms.vo;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 分类出参 VO。
 *
 * <h3>为什么不让 Entity 直接出参</h3>
 * <p>与 {@code CmsArticleVO} 同口径：
 * <ul>
 *   <li><b>不外泄审计列</b>：{@code create_by / update_by} 是内部运营信息。</li>
 *   <li><b>补展示语义</b>：库里 {@code status} 是 {@code 0~4}，
 *       前端拿到数字还要自己维护中文映射表。这里直接给
 *       {@code statusDesc} / {@code statusColor}，前端零逻辑渲染。</li>
 * </ul>
 *
 * <h3>⚠️ 字段名从 {@code sort} 改成 {@code sortNo}</h3>
 * <p>与实体、库表列 {@code sort_no} 对齐。前端分类列表/编辑表单里的
 * 排序字段名要跟着改，否则出现"提交了但排序没变"（后端收到 null，按 0 处理）。
 *
 * <h3>{@code articleCount} 是跨表算出来的，Entity 装不下</h3>
 * <p>"这个分类下有多少篇文章"在 {@code cms_category} 里没有对应列，
 * 必须去 {@code cms_article} 数。列表接口用<b>一次 {@code GROUP BY} 查询</b>
 * 拿到本页所有分类的计数（避免每行一条 SQL）；
 * 树接口则一次拿全部（分类总量小）。
 */
@Data
public class CategoryVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 分类 ID。 */
    private Long id;

    /** 父分类 ID，0 表示顶级。 */
    private Long parentId;

    /** 分类编码，业务唯一（如 {@code TECH_BE}）。 */
    private String categoryCode;

    /** 分类名称（库表列名为 {@code category_name}）。 */
    private String categoryName;

    /** 层级：1 一级 / 2 二级 / 3 三级。 */
    private Integer level;

    /** 同级排序号，越小越靠前（原字段名 {@code sort}，已随库表改为 {@code sortNo}）。 */
    private Integer sortNo;

    /** 分类描述。 */
    private String description;

    /** 状态码：0 草稿 / 1 待审批 / 2 已启用 / 3 已驳回 / 4 已停用。 */
    private Integer status;

    /** 状态中文（"草稿" / "待审批" / "已启用" / "已驳回" / "已停用"）。 */
    private String statusDesc;

    /** 状态对应的前端标签颜色：info / warning / success / danger。 */
    private String statusColor;

    /** 是否末级：0 否 / 1 是。文章原则上只挂末级。 */
    private Integer isLeaf;

    /** 该分类下的文章数（已删除的不计）。 */
    private Long articleCount;

    /** 创建时间。 */
    private LocalDateTime createTime;

    /** 最后更新时间。 */
    private LocalDateTime updateTime;
}
