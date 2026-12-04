package com.cms.vo;

import com.cms.util.TreeNode;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 分类树节点 VO（用于 GET /api/category/tree 返回）。
 *
 * <p>由 Category 实体转换而来，仅保留前端渲染树所需字段，
 * 实现 {@link TreeNode} 以接入 {@link com.cms.util.TreeUtils} 的通用组装。</p>
 */
@Data
public class CategoryTreeVO implements TreeNode<CategoryTreeVO>, Serializable {

    private static final long serialVersionUID = 1L;

    /** 分类ID */
    private Long id;

    /** 节点文字（分类名称） */
    private String label;

    /** 父级ID，根节点为 0 */
    private Long parentId;

    /** 层级 */
    private Integer level;

    /** 排序号 */
    private Integer sortNo;

    /** 状态：0草稿 1待审批 2已启用 3已驳回 4已停用 */
    private Integer status;

    /** 子节点 */
    private List<CategoryTreeVO> children;

    /* ---------- TreeNode 契约适配 ---------- */

    @Override
    public Long getNodeId() {
        return id;
    }

    @Override
    public Long getNodeParentId() {
        return parentId;
    }

    @Override
    public Integer getNodeSort() {
        return sortNo;
    }
}
