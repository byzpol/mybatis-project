package com.cms.util;

import java.util.List;

/**
 * 树节点通用契约。
 *
 * <p>任何需要被 {@link TreeUtils} 组装成树的 VO，实现本接口并提供
 * 节点ID、父ID、排序号与子节点集合即可，工具类因此可复用于分类树、
 * 菜单树、部门树等任意自关联结构。</p>
 *
 * @param <T> 实现类自身类型
 */
public interface TreeNode<T> {

    /** 节点ID */
    Long getNodeId();

    /** 父节点ID，根节点父ID为约定的根值（如 0） */
    Long getNodeParentId();

    /** 同级排序号，数字越小越靠前；可为空 */
    Integer getNodeSort();

    /** 子节点集合 */
    List<T> getChildren();

    /** 设置子节点集合 */
    void setChildren(List<T> children);
}
