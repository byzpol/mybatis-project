package com.lab.cms.util;

import java.util.List;

/**
 * 树节点通用契约。
 *
 * <p>来源：B 的 {@code com.cms.util.TreeNode}，迁包而来（方法签名一字未改）。
 *
 * <p>任何需要被 {@link TreeUtils} 组装成树的 VO，实现本接口并提供
 * 节点 ID、父 ID、排序号与子节点集合即可。工具类因此可复用于分类树、菜单树、
 * 部门树等任意自关联结构 —— 而不必为每种树各写一份递归。
 *
 * <p>⚠️ 注意本接口的方法名是 {@code getNodeId} / {@code getNodeParentId} /
 * {@code getNodeSort}，而<b>不是</b> {@code getId} / {@code getParentId}。
 * 原因：BO/VO 上通常已经有 {@code getId()}（业务主键），
 * 若接口也叫 {@code getId()}，实现类会出现"同一个方法服务两个语义"的歧义
 * （比如某天树节点的 ID 想用别的字段）。加 {@code Node} 前缀把它和业务字段分开。
 *
 * @param <T> 实现类自身类型（自引用泛型，保证 {@code children} 是同类型集合）
 */
public interface TreeNode<T> {

    /** 节点 ID */
    Long getNodeId();

    /** 父节点 ID，根节点父 ID 为约定的根值（本工程是 0） */
    Long getNodeParentId();

    /** 同级排序号，数字越小越靠前；可为空（空排最后） */
    Integer getNodeSort();

    /** 子节点集合 */
    List<T> getChildren();

    /** 设置子节点集合 */
    void setChildren(List<T> children);
}
