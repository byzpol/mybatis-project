package com.lab.cms.service;

import com.lab.cms.dto.DeptSaveDTO;
import com.lab.cms.dto.ListQueryDTO;
import com.lab.cms.vo.DeptVO;

import java.util.List;

/**
 * 部门管理服务（组织架构 + 数据权限的载体）。
 */
public interface DeptService {

    /** 平铺列表（带每部门用户数） */
    List<DeptVO> list(ListQueryDTO query);

    /** 树形列表 */
    List<DeptVO> tree(ListQueryDTO query);

    /** 详情 */
    DeptVO detail(Long id);

    /** 新增 */
    Long create(DeptSaveDTO dto);

    /** 修改（支持移动子树，会级联维护 ancestors） */
    void update(Long id, DeptSaveDTO dto);

    /** 删除（有子部门 / 有用户 拒绝） */
    void delete(Long id);
}
