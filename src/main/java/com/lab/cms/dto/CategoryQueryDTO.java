package com.lab.cms.dto;

import com.lab.cms.common.result.PageQuery;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serializable;

/**
 * 分类列表查询入参（分页）。
 *
 * <h3>为什么继承 {@code PageQuery}</h3>
 * <p>分类数量有限（本项目种子 10 条），本可以不假分页。
 * 但仍然分页，理由是<b>结构与文章域保持一致</b>：前端只需要一套
 * {@code PageTable} 组件就能渲染两个列表页，且 {@code size ≤ 100} 的保护
 * 由 {@link PageQuery#normalize()} 统一提供。
 *
 * <h3>所有字段可选</h3>
 * <p>为 {@code null} 表示该条件不参与过滤。
 * 特别地 {@code parentId = 0} 是一个<b>有意义的筛选值</b>（"只看顶级分类"），
 * 所以判断必须用 {@code != null} 而不是 {@code > 0}。
 *
 * <h3>⚠️ 已删除 {@code auditStatus}</h3>
 * <p>库表 {@code cms_category} 不再有 {@code audit_status} 列，
 * 审批语义并进了 {@code status} 的 5 态。
 * 要筛"待审批的分类"传 {@code status=1} 即可，不需要单独的参数。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class CategoryQueryDTO extends PageQuery implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 分类名称关键字，模糊匹配。 */
    private String categoryName;

    /** 分类编码，精确匹配（业务唯一列，用于跨系统对接时定位）。 */
    private String categoryCode;

    /** 父分类 ID 精确过滤。{@code 0} 是合法值（查顶级分类），别用 {@code > 0} 过滤。 */
    private Long parentId;

    /**
     * 状态：0 草稿 / 1 待审批 / 2 已启用 / 3 已驳回 / 4 已停用。
     * <p>⚠️ 这里的 {@code 1} 是<b>待审批</b>，不是"启用" —— 与 A 原来的 2 态口径相反。
     */
    private Integer status;

    /** 是否末级：0 否 / 1 是。可选，用于"只查末级分类"（文章挂载时用）。 */
    private Integer isLeaf;
}
