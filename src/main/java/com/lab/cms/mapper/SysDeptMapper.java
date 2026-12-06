package com.lab.cms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lab.cms.entity.SysDept;
import com.lab.cms.vo.DeptVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 部门 Mapper。
 */
@Mapper
public interface SysDeptMapper extends BaseMapper<SysDept> {

    /**
     * 查某部门及全部子孙部门的ID（含自己）。
     *
     * <p>用 {@code FIND_IN_SET(#{deptId}, ancestors)} 一次捞出整棵子树 ——
     * 这是 ancestors 祖先串存在的全部意义。等价递归写法要发 N 次查询。
     */
    List<Long> selectSubtreeIds(@Param("deptId") Long deptId);

    /** 统计部门下用户数（删除前校验） */
    Long countUsersByDeptId(@Param("deptId") Long deptId);

    /** 统计直接子部门数（删除前校验） */
    Long countChildrenByParentId(@Param("parentId") Long parentId);

    /** 部门列表（带用户数，列表页展示用） */
    List<DeptVO> selectDeptListWithUserCount();

    /**
     * 移动部门后，级联更新所有子孙的祖先串（把前缀 oldPath 换成 newPath）。
     *
     * @param deptId  被移动的部门ID
     * @param oldPath 移动前的路径，如 "0,100,101"
     * @param newPath 移动后的路径，如 "0,200,101"
     * @return 受影响的执行行数（子孙数）
     */
    int updateDescendantsAncestors(@Param("deptId") Long deptId,
                                   @Param("oldPath") String oldPath,
                                   @Param("newPath") String newPath);
}
