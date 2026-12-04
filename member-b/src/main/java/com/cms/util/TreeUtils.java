package com.cms.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 无限级树递归组装工具类。
 *
 * <p>把一次性查出的扁平节点集合（避免递归查库）按 parentId 分组，
 * 再从根节点开始递归挂载 children，时间复杂度 O(n)。</p>
 *
 * <p>工具类为无状态静态方法，通过 {@link TreeNode} 泛型契约工作，
 * 可复用于分类树、菜单树、部门树等任意自关联结构。</p>
 */
public final class TreeUtils {

    /** 默认根父ID：根节点的 parentId 统一为 0 */
    public static final Long ROOT_PARENT_ID = 0L;

    private TreeUtils() {
    }

    /**
     * 以默认根父ID 0 组装树。
     *
     * @param list 扁平节点集合
     * @param <T>  树节点类型
     * @return 根级节点（已含完整子树）；入参为空时返回空集合
     */
    public static <T extends TreeNode<T>> List<T> buildTree(List<T> list) {
        return buildTree(list, ROOT_PARENT_ID);
    }

    /**
     * 组装树。
     *
     * @param list   扁平节点集合
     * @param rootId 根父ID，挂载该 parentId 下的节点
     * @param <T>    树节点类型
     * @return 根级节点（已含完整子树）
     */
    public static <T extends TreeNode<T>> List<T> buildTree(List<T> list, Long rootId) {
        if (list == null || list.isEmpty()) {
            return new ArrayList<>();
        }
        Long root = rootId == null ? ROOT_PARENT_ID : rootId;
        // 按父ID分组：父ID为空的节点归入根，避免 NPE
        Map<Long, List<T>> parentMap = list.stream()
                .collect(Collectors.groupingBy(
                        node -> node.getNodeParentId() == null ? root : node.getNodeParentId()));
        return assembleChildren(root, parentMap, new HashSet<>());
    }

    /**
     * 递归挂载某父节点下的子节点。
     *
     * @param parentId 当前父ID
     * @param parentMap 父ID → 子节点集合
     * @param visited 已访问节点ID，用于检测环
     */
    private static <T extends TreeNode<T>> List<T> assembleChildren(
            Long parentId, Map<Long, List<T>> parentMap, Set<Long> visited) {

        List<T> nodes = parentMap.get(parentId);
        if (nodes == null || nodes.isEmpty()) {
            return new ArrayList<>();
        }

        // 同级按 sortNo 升序，null 排最后
        List<T> sorted = nodes.stream()
                .sorted(Comparator.comparing(TreeNode::getNodeSort,
                        Comparator.nullsLast(Integer::compareTo)))
                .collect(Collectors.toList());

        for (T node : sorted) {
            Long nodeId = node.getNodeId();
            // 环检测：节点重复出现说明父子关系成环，直接报错而非栈溢出
            if (nodeId != null && !visited.add(nodeId)) {
                throw new IllegalStateException("检测到树形数据存在环，节点ID=" + nodeId);
            }
            node.setChildren(assembleChildren(nodeId, parentMap, visited));
        }
        return sorted;
    }

    /**
     * 查找孤儿节点：父ID既不等于根、也不在集合节点ID中的节点（数据异常，用于校验）。
     *
     * @param list 扁平节点集合
     * @param <T>  树节点类型
     * @return 孤儿节点集合；数据正常时为空
     */
    public static <T extends TreeNode<T>> List<T> findOrphanNodes(List<T> list) {
        if (list == null || list.isEmpty()) {
            return Collections.emptyList();
        }
        Set<Long> idSet = list.stream()
                .map(TreeNode::getNodeId)
                .collect(Collectors.toSet());
        return list.stream()
                .filter(node -> node.getNodeParentId() != null
                        && !ROOT_PARENT_ID.equals(node.getNodeParentId())
                        && !idSet.contains(node.getNodeParentId()))
                .collect(Collectors.toList());
    }
}
