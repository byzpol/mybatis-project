package com.lab.cms.util;

import com.lab.cms.vo.DeptVO;
import com.lab.cms.vo.PermissionVO;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 树构建工具（菜单树、部门树）。
 *
 * <h3>为什么用一次遍历 + 哈希表，而不是递归查子节点</h3>
 * <p>平铺列表建树的经典做法是"对每个节点递归找它的子节点"，
 * 复杂度 O(n²)，几百条权限点时会有肉眼可见的卡顿。
 * 这里先建 {@code parentId → 子节点列表} 的索引，再挂树，整体 O(n)。
 *
 * <h3>⚠️ 对"孤儿节点"的处理</h3>
 * <p>若某个节点的 parentId 指向一个不存在（或已被过滤掉）的父节点，
 * 它会被当作顶级节点返回 —— 而不是被静默丢弃。
 * 理由：静默丢数据会导致"明明授权了菜单却看不到"，排查成本极高；
 * 挂在顶层反而能立刻被测试发现。
 */
public final class TreeUtil {

    private TreeUtil() {
    }

    /** 菜单/权限树 */
    public static List<PermissionVO> buildPermissionTree(List<PermissionVO> flat) {
        if (flat == null || flat.isEmpty()) {
            return new ArrayList<>();
        }
        Set<Long> ids = new HashSet<>();
        Map<Long, List<PermissionVO>> childrenIndex = new LinkedHashMap<>();
        for (PermissionVO node : flat) {
            ids.add(node.getId());
            Long parentId = node.getParentId() == null ? 0L : node.getParentId();
            childrenIndex.computeIfAbsent(parentId, k -> new ArrayList<>()).add(node);
        }

        List<PermissionVO> roots = new ArrayList<>();
        for (PermissionVO node : flat) {
            List<PermissionVO> children = childrenIndex.get(node.getId());
            if (children != null && !children.isEmpty()) {
                node.setChildren(children);
            }
            Long parentId = node.getParentId() == null ? 0L : node.getParentId();
            // 父节点不在本批数据里 → 当根节点处理，不丢数据
            if (parentId == 0L || !ids.contains(parentId)) {
                roots.add(node);
            }
        }
        return roots;
    }

    /** 部门树 */
    public static List<DeptVO> buildDeptTree(List<DeptVO> flat) {
        if (flat == null || flat.isEmpty()) {
            return new ArrayList<>();
        }
        Set<Long> ids = new HashSet<>();
        Map<Long, List<DeptVO>> childrenIndex = new LinkedHashMap<>();
        for (DeptVO node : flat) {
            ids.add(node.getId());
            Long parentId = node.getParentId() == null ? 0L : node.getParentId();
            childrenIndex.computeIfAbsent(parentId, k -> new ArrayList<>()).add(node);
        }

        List<DeptVO> roots = new ArrayList<>();
        for (DeptVO node : flat) {
            List<DeptVO> children = childrenIndex.get(node.getId());
            if (children != null && !children.isEmpty()) {
                node.setChildren(children);
            }
            Long parentId = node.getParentId() == null ? 0L : node.getParentId();
            if (parentId == 0L || !ids.contains(parentId)) {
                roots.add(node);
            }
        }
        return roots;
    }
}
