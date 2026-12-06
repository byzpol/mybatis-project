package com.lab.cms.util;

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
 * <p>来源：B 的 {@code com.cms.util.TreeUtils}，迁包而来（逻辑未改）。
 *
 * <p>把一次性查出的扁平节点集合（避免递归查库）按 parentId 分组，
 * 再从根节点开始递归挂载 children，时间复杂度 O(n)。
 *
 * <h3>为什么必须"一次查完再组装"</h3>
 * <p>若改成"查一级 → 对每个节点再查子级"，N 个节点就是 N+1 次 SQL。
 * 分类只有十几条时看不出来，等标签、菜单、部门都用这种写法，
 * 首页加载会变成几十次查询 —— 这是最典型的 N+1 问题。
 *
 * <h3>两个容易被忽略的保护</h3>
 * <ul>
 *   <li><b>环检测</b>：父 ID 指回自己的子孙时，递归会无限下去直接 StackOverflow。
 *       这里用 visited 集合挡住，并抛出明确异常（比"栈溢出"好排查一百倍）。</li>
 *   <li><b>null 父 ID 归入根</b>：脏数据里 parentId 为 null 的节点若被丢掉，
 *       会在页面上"消失"，用户以为数据丢了。归入根至少能看见。</li>
 * </ul>
 */
public final class TreeUtils {

    /** 默认根父 ID：根节点的 parentId 统一为 0 */
    public static final Long ROOT_PARENT_ID = 0L;

    private TreeUtils() {
    }

    /**
     * 以默认根父 ID 0 组装树。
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
     * @param rootId 根父 ID，挂载该 parentId 下的节点
     * @param <T>    树节点类型
     * @return 根级节点（已含完整子树）
     */
    public static <T extends TreeNode<T>> List<T> buildTree(List<T> list, Long rootId) {
        if (list == null || list.isEmpty()) {
            return new ArrayList<>();
        }
        Long root = rootId == null ? ROOT_PARENT_ID : rootId;
        // 按父 ID 分组：父 ID 为空的节点归入根，避免 NPE
        Map<Long, List<T>> parentMap = list.stream()
                .collect(Collectors.groupingBy(
                        node -> node.getNodeParentId() == null ? root : node.getNodeParentId()));
        return assembleChildren(root, parentMap, new HashSet<>());
    }

    /**
     * 递归挂载某父节点下的子节点。
     *
     * @param parentId  当前父 ID
     * @param parentMap 父 ID → 子节点集合
     * @param visited   已访问节点 ID，用于检测环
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
     * 查找孤儿节点：父 ID 既不等于根、也不在集合节点 ID 中的节点（数据异常，用于校验）。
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
