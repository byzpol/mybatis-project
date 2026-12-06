package com.lab.cms.service;

import com.lab.cms.dto.ListQueryDTO;
import com.lab.cms.dto.PermissionSaveDTO;
import com.lab.cms.vo.PermissionMatrixVO;
import com.lab.cms.vo.PermissionVO;

import java.util.List;

/**
 * 权限点（菜单/按钮/接口）管理服务。
 */
public interface PermissionService {

    /** 平铺列表（支持关键字/类型/状态过滤） */
    List<PermissionVO> list(ListQueryDTO query);

    /** 树形列表 */
    List<PermissionVO> tree(ListQueryDTO query);

    /** 全部菜单树（角色授权面板的左侧树） */
    List<PermissionVO> menuTree();

    /** 详情 */
    PermissionVO detail(Long id);

    /** 新增 */
    Long create(PermissionSaveDTO dto);

    /** 修改 */
    void update(Long id, PermissionSaveDTO dto);

    /** 删除（有子节点 / 被角色使用时按规则拒绝） */
    void delete(Long id);

    /** 角色 × 权限矩阵（答辩演示用） */
    PermissionMatrixVO matrix();
}
